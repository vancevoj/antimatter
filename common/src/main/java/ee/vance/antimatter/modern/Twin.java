package ee.vance.antimatter.modern;

import net.minecraft.client.animation.KeyframeAnimation;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A copy of a model that another core may pose. Only what a pose changes is made anew: the model itself, its parts and
 * its animations. Boxes, textures and everything else that never changes stay shared. A model that holds something this
 * class cannot be sure about gets no copy.
 */
final class Twin {
    private static final sun.misc.Unsafe UNSAFE;

    static {
        try {
            Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            UNSAFE = (sun.misc.Unsafe) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    final Model<?> model;
    /** In the same order as the first one's {@code allParts()}. */
    final List<ModelPart> parts;

    private Twin(Model<?> model) {
        this.model = model;
        this.parts = model.allParts();
    }

    static final class CannotCopy extends RuntimeException {
        CannotCopy(String what) {
            super(what);
        }
    }

    static Twin of(Model<?> model) {
        IdentityHashMap<Object, Object> made = new IdentityHashMap<>();
        try {
            Model<?> m = (Model<?>) copy(model, made);
            m.antimatter$owner = null;
            m.antimatter$posed = null;
            if (m.allParts().size() != model.allParts().size()) throw new CannotCopy("parts got lost");
            return new Twin(m);
        } catch (ReflectiveOperationException e) {
            throw new CannotCopy(e.toString());
        }
    }

    /** Every pose works on objects of these packages; PartPose, boxes and definitions of animations are only read. */
    private static boolean own(Class<?> c) {
        if (c == PartPose.class || c == ModelPart.Cube.class || c == ModelPart.Polygon.class || c == ModelPart.Vertex.class || c.isEnum()) return false;
        if (c == KeyframeAnimation.class || c.getEnclosingClass() == KeyframeAnimation.class) return true;
        return c.getName().startsWith("net.minecraft.client.model.");
    }

    private static Object copy(Object o, IdentityHashMap<Object, Object> made) throws ReflectiveOperationException {
        if (o == null || o instanceof String || o instanceof Number || o instanceof Boolean || o instanceof Enum<?>) return o;
        Object done = made.get(o);
        if (done != null) return done;
        Class<?> c = o.getClass();
        if (o instanceof Object[] a) {
            Object[] b = a.clone();
            made.put(o, b);
            for (int i = 0; i < b.length; i++) b[i] = copy(a[i], made);
            return b;
        }
        if (c.isArray()) {
            Object b = java.lang.reflect.Array.newInstance(c.getComponentType(), java.lang.reflect.Array.getLength(o));
            System.arraycopy(o, 0, b, 0, java.lang.reflect.Array.getLength(o));
            made.put(o, b);
            return b;
        }
        if (o instanceof List<?> l) {
            if (!holds(l, made)) return o;
            List<Object> b = new ArrayList<>(l.size());
            for (Object x : l) b.add(copy(x, made));
            made.put(o, b);
            return b;
        }
        if (o instanceof Map<?, ?> m) {
            if (!holds(m.values(), made) && !holds(m.keySet(), made)) return o;
            // The order of a part's children is the order they are drawn in.
            Map<Object, Object> b = o instanceof java.util.EnumMap<?, ?> ? enumMap(m) : new LinkedHashMap<>(m.size() * 2);
            for (var e : m.entrySet()) b.put(copy(e.getKey(), made), copy(e.getValue(), made));
            made.put(o, b);
            return b;
        }
        if (c.isHidden()) { // a lambda: fine as long as it does not hold a part of the first one
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                f.setAccessible(true);
                Object x = f.get(o);
                if (x != null && (own(x.getClass()) || x instanceof Object[] || x instanceof Iterable<?> || x instanceof Map<?, ?> || x.getClass().isHidden())) throw new CannotCopy(c.getName() + " holds " + x.getClass().getName());
            }
            return o;
        }
        if (!own(c)) {
            if (o instanceof Iterable<?> || o instanceof Map<?, ?> || o instanceof net.minecraft.util.RandomSource || !Company.known(c)) throw new CannotCopy(c.getName());
            return o;
        }
        if (c.isRecord()) {
            RecordComponent[] parts = c.getRecordComponents();
            Class<?>[] types = new Class<?>[parts.length];
            Object[] values = new Object[parts.length];
            for (int i = 0; i < parts.length; i++) {
                types[i] = parts[i].getType();
                Field f = c.getDeclaredField(parts[i].getName());
                f.setAccessible(true);
                values[i] = copy(f.get(o), made);
            }
            Constructor<?> k = c.getDeclaredConstructor(types);
            k.setAccessible(true);
            Object b = k.newInstance(values);
            made.put(o, b);
            return b;
        }
        Object b = UNSAFE.allocateInstance(c);
        made.put(o, b);
        for (Class<?> k = c; k != Object.class; k = k.getSuperclass()) {
            if (!own(k)) throw new CannotCopy(k.getName());
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                Object x = f.get(o);
                f.set(b, f.getType().isPrimitive() || f.getName().startsWith("antimatter$") ? x : copy(x, made));
            }
        }
        return b;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<Object, Object> enumMap(Map<?, ?> m) {
        return new java.util.EnumMap((java.util.EnumMap) m);
    }

    /** Whether anything in it has to be made anew. */
    private static boolean holds(Iterable<?> l, IdentityHashMap<Object, Object> made) {
        for (Object x : l) if (x != null && (own(x.getClass()) || x instanceof Object[] || x instanceof List<?> || x instanceof Map<?, ?> || x.getClass().isHidden())) return true;
        return false;
    }
}
