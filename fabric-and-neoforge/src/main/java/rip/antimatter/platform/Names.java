package rip.antimatter.platform;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles.Lookup;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Names of Minecraft's members as the loader's game has them. The build sends every lookup by name in our code here and
 * writes the table (tools/Strings).
 */
public final class Names {
    /** "owner f name" and "owner m name" with dotted owners. */
    private static final Map<String, List<String>> TABLE = new HashMap<>();

    static {
        try (var in = Names.class.getResourceAsStream("/antimatter-names.txt")) {
            if (in != null) for (String l : new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList()) {
                String[] p = Here.names(l).split(" ");
                TABLE.put(p[0].replace('/', '.') + " " + p[1] + " " + p[2], List.of(p).subList(3, p.length));
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private Names() {
    }

    private static List<String> all(String owner, String kind, String name) {
        List<String> l = TABLE.get(owner.replace('/', '.') + kind + name);
        return l == null ? List.of(name) : l;
    }

    public static boolean is(String owner, String running, String mojang) {
        return all(owner, " m ", mojang).contains(running) || all(owner, " f ", mojang).contains(running);
    }

    /** Running member name (they are unique in Fabric's and Forge's names) to Mojang's. */
    private static final Map<String, String> BACK = new HashMap<>();
    private static final java.util.regex.Pattern MEMBER = java.util.regex.Pattern.compile("(?:method|field|comp)_\\d+|[mf]_\\d+_");

    static {
        TABLE.forEach((k, l) -> l.forEach(n -> BACK.put(n, k.substring(k.lastIndexOf(' ') + 1))));
    }

    private static String back(String s) {
        return s.contains("_") ? MEMBER.matcher(s).replaceAll(m -> java.util.regex.Matcher.quoteReplacement(BACK.getOrDefault(m.group(), m.group()))) : s;
    }

    /**
     * Another mod's patch class with the members' names as Mojang calls them, so that every check here can read it. Its
     * own names come first from the list Fabric's build tool puts next to a mod's patches.
     */
    public static org.objectweb.asm.tree.ClassNode readable(String patch, org.objectweb.asm.tree.ClassNode node) {
        if (node == null || patch.startsWith("rip.antimatter.")) return node;
        var names = references(patch);
        String own = patch.replace('.', '/');
        for (var m : node.methods) {
            texts(m.visibleAnnotations, names, own);
            texts(m.invisibleAnnotations, names, own);
            m.name = back(m.name);
            if (m.instructions != null) for (var i : m.instructions) {
                if (i instanceof org.objectweb.asm.tree.MethodInsnNode c) c.name = back(c.name);
                else if (i instanceof org.objectweb.asm.tree.FieldInsnNode f) f.name = back(f.name);
            }
        }
        for (var f : node.fields) f.name = back(f.name);
        return node;
    }

    private static void texts(List<org.objectweb.asm.tree.AnnotationNode> all, org.spongepowered.asm.mixin.refmap.IReferenceMapper names, String own) {
        if (all != null) for (var a : all) if (a.values != null) a.values.replaceAll(v -> text(v, names, own));
    }

    private static Object text(Object v, org.spongepowered.asm.mixin.refmap.IReferenceMapper names, String own) {
        if (v instanceof String s) return back(names == null ? s : names.remap(own, s));
        if (v instanceof List<?> l) {
            List<Object> out = new java.util.ArrayList<>(l.size());
            for (Object o : l) out.add(text(o, names, own));
            return out;
        }
        if (v instanceof org.objectweb.asm.tree.AnnotationNode a && a.values != null) a.values.replaceAll(x -> text(x, names, own));
        return v;
    }

    private static org.spongepowered.asm.mixin.refmap.IReferenceMapper references(String patch) {
        for (var config : PatchLists.all()) {
            if (config.getMixinPackage() == null || !patch.startsWith(config.getMixinPackage())) continue;
            try {
                var m = config.getClass().getMethod("getReferenceMapper");
                m.setAccessible(true);
                return (org.spongepowered.asm.mixin.refmap.IReferenceMapper) m.invoke(config);
            } catch (ReflectiveOperationException | RuntimeException unknown) {
                return null;
            }
        }
        return null;
    }

    /** The class or whichever of its parents declares it under that name. */
    private static List<String> candidates(Class<?> c, String kind, String name) {
        Set<String> out = new LinkedHashSet<>();
        collect(c, kind, name, out);
        out.add(name);
        return List.copyOf(out);
    }

    private static void collect(Class<?> c, String kind, String name, Set<String> out) {
        if (c == null || c == Object.class) return;
        List<String> l = TABLE.get(c.getName() + kind + name);
        if (l != null) out.addAll(l);
        collect(c.getSuperclass(), kind, name, out);
        for (Class<?> i : c.getInterfaces()) collect(i, kind, name, out);
    }

    private interface Find<T, E extends Exception> {
        T by(String name) throws E;
    }

    private static <T, E extends ReflectiveOperationException> T find(Class<?> c, String kind, String name, Find<T, E> f) throws E {
        E first = null;
        for (String n : candidates(c, kind, name)) {
            try {
                return f.by(n);
            } catch (ReflectiveOperationException e) {
                @SuppressWarnings("unchecked") E x = (E) e;
                if (first == null) first = x;
            }
        }
        throw first;
    }

    public static Field getDeclaredField(Class<?> c, String n) throws NoSuchFieldException { return find(c, " f ", n, c::getDeclaredField); }
    public static Field getField(Class<?> c, String n) throws NoSuchFieldException { return find(c, " f ", n, c::getField); }
    public static Method getDeclaredMethod(Class<?> c, String n, Class<?>... p) throws NoSuchMethodException { return find(c, " m ", n, x -> c.getDeclaredMethod(x, p)); }
    public static Method getMethod(Class<?> c, String n, Class<?>... p) throws NoSuchMethodException { return find(c, " m ", n, x -> c.getMethod(x, p)); }
    public static MethodHandle findVirtual(Lookup l, Class<?> c, String n, MethodType t) throws NoSuchMethodException, IllegalAccessException { return handle(c, " m ", n, x -> l.findVirtual(c, x, t)); }
    public static MethodHandle findStatic(Lookup l, Class<?> c, String n, MethodType t) throws NoSuchMethodException, IllegalAccessException { return handle(c, " m ", n, x -> l.findStatic(c, x, t)); }
    public static MethodHandle findSpecial(Lookup l, Class<?> c, String n, MethodType t, Class<?> s) throws NoSuchMethodException, IllegalAccessException { return handle(c, " m ", n, x -> l.findSpecial(c, x, t, s)); }
    public static MethodHandle findGetter(Lookup l, Class<?> c, String n, Class<?> t) throws NoSuchFieldException, IllegalAccessException { return field(c, n, x -> l.findGetter(c, x, t)); }
    public static MethodHandle findSetter(Lookup l, Class<?> c, String n, Class<?> t) throws NoSuchFieldException, IllegalAccessException { return field(c, n, x -> l.findSetter(c, x, t)); }
    public static MethodHandle findStaticGetter(Lookup l, Class<?> c, String n, Class<?> t) throws NoSuchFieldException, IllegalAccessException { return field(c, n, x -> l.findStaticGetter(c, x, t)); }
    public static MethodHandle findStaticSetter(Lookup l, Class<?> c, String n, Class<?> t) throws NoSuchFieldException, IllegalAccessException { return field(c, n, x -> l.findStaticSetter(c, x, t)); }
    public static VarHandle findVarHandle(Lookup l, Class<?> c, String n, Class<?> t) throws NoSuchFieldException, IllegalAccessException { return field(c, n, x -> l.findVarHandle(c, x, t)); }
    public static VarHandle findStaticVarHandle(Lookup l, Class<?> c, String n, Class<?> t) throws NoSuchFieldException, IllegalAccessException { return field(c, n, x -> l.findStaticVarHandle(c, x, t)); }

    private static <T> T handle(Class<?> c, String kind, String n, Find<T, ReflectiveOperationException> f) throws NoSuchMethodException, IllegalAccessException {
        try {
            return find(c, kind, n, f);
        } catch (NoSuchMethodException | IllegalAccessException e) {
            throw e;
        } catch (ReflectiveOperationException e) {
            throw new NoSuchMethodException(e.toString());
        }
    }

    private static <T> T field(Class<?> c, String n, Find<T, ReflectiveOperationException> f) throws NoSuchFieldException, IllegalAccessException {
        try {
            return find(c, " f ", n, f);
        } catch (NoSuchFieldException | IllegalAccessException e) {
            throw e;
        } catch (ReflectiveOperationException e) {
            throw new NoSuchFieldException(e.toString());
        }
    }
}
