package ee.vance.antimatter.replay;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * State fingerprint of a block entity: one long per instance field of its own class hierarchy (below
 * {@link BlockEntity}), with small helper objects one level deep (a chest's lid controller, an openers counter) and
 * item stacks by identity, count and item. Compared every frame for cached block entities: a change, whoever made it
 * (client ticker, a mod packet handler, another block entity), sends the entry to an immediate re-check in the same
 * frame. This is the read-side equivalent of a field-write version barrier and needs no class transform.
 *
 * <p>Blind spots: state held outside the block entity (static maps, objects two levels deep, the world through
 * unhooked getters). Those stay covered by periodic re-checks only.
 */
final class StateProbe {
    /**
     * Field reader: {@code sun.misc.Unsafe} reads at a fixed offset when available (intrinsics, no access checks, no
     * boxing; read-only), plain reflection otherwise. Phase 4: the reflective path dominated the per-block-entity cost.
     */
    private static final sun.misc.Unsafe UNSAFE = unsafe();
    private static final int K_INT = 0;
    private static final int K_FLOAT = 1;
    private static final int K_BOOLEAN = 2;
    private static final int K_LONG = 3;
    private static final int K_DOUBLE = 4;
    private static final int K_BYTE = 5;
    private static final int K_SHORT = 6;
    private static final int K_CHAR = 7;
    private static final int K_OBJECT = 8;

    private static sun.misc.Unsafe unsafe() {
        try {
            Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            return (sun.misc.Unsafe) f.get(null);
        } catch (Throwable t) {
            return null;
        }
    }

    static final class Acc {
        final Field field;
        final int kind;
        final long offset;

        @SuppressWarnings("deprecation")
        Acc(Field f) {
            this.field = f;
            Class<?> t = f.getType();
            this.kind = t == int.class ? K_INT : t == float.class ? K_FLOAT : t == boolean.class ? K_BOOLEAN : t == long.class ? K_LONG
                    : t == double.class ? K_DOUBLE : t == byte.class ? K_BYTE : t == short.class ? K_SHORT : t == char.class ? K_CHAR : K_OBJECT;
            long off = -1;
            if (UNSAFE != null && !f.getDeclaringClass().isHidden() && !f.getDeclaringClass().isRecord()) {
                try {
                    off = UNSAFE.objectFieldOffset(f);
                } catch (Throwable ignored) {
                }
            }
            this.offset = off;
        }

        long read(Object o) {
            if (offset < 0) {
                return slow(o);
            }
            return switch (kind) {
                case K_INT -> UNSAFE.getInt(o, offset);
                case K_FLOAT -> Float.floatToRawIntBits(UNSAFE.getFloat(o, offset));
                case K_BOOLEAN -> UNSAFE.getBoolean(o, offset) ? 1 : 0;
                case K_LONG -> UNSAFE.getLong(o, offset);
                case K_DOUBLE -> Double.doubleToRawLongBits(UNSAFE.getDouble(o, offset));
                case K_BYTE -> UNSAFE.getByte(o, offset);
                case K_SHORT -> UNSAFE.getShort(o, offset);
                case K_CHAR -> UNSAFE.getChar(o, offset);
                default -> objectSafe(UNSAFE.getObject(o, offset));
            };
        }

        /** Same guard as the reflective path: a mod collection or a helper class may throw while we look at it. */
        private static long objectSafe(Object v) {
            try {
                return object(v, true);
            } catch (RuntimeException | LinkageError ex) {
                return System.identityHashCode(v);
            }
        }

        private long slow(Object o) {
            return value(field, o);
        }
    }

    private static final ClassValue<Acc[]> OWN_ACC = new ClassValue<>() {
        @Override
        protected Acc[] computeValue(Class<?> type) {
            Field[] f = OWN.get(type);
            Acc[] out = new Acc[f.length];
            for (int i = 0; i < f.length; i++) {
                out[i] = new Acc(f[i]);
            }
            return out;
        }
    };

    private static final ClassValue<Acc[]> NESTED_ACC = new ClassValue<>() {
        @Override
        protected Acc[] computeValue(Class<?> type) {
            Field[] f = NESTED.get(type);
            Acc[] out = new Acc[f.length];
            for (int i = 0; i < f.length; i++) {
                out[i] = new Acc(f[i]);
            }
            return out;
        }
    };
    private static final int MAX_NESTED = 16;
    private static final int MAX_ELEMENTS = 8;

    private static final ClassValue<Field[]> OWN = new ClassValue<>() {
        @Override
        protected Field[] computeValue(Class<?> type) {
            List<Field> out = new ArrayList<>();
            for (Class<?> c = type; c != null && c != BlockEntity.class && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers()) && open(f)) {
                        out.add(f);
                    }
                }
            }
            return out.toArray(new Field[0]);
        }
    };

    private static final ClassValue<Field[]> NESTED = new ClassValue<>() {
        @Override
        protected Field[] computeValue(Class<?> type) {
            if (!descend(type)) {
                return new Field[0];
            }
            List<Field> out = new ArrayList<>();
            for (Class<?> c = type; c != null && c != Object.class && out.size() < MAX_NESTED; c = c.getSuperclass()) {
                if (c.getName().startsWith("java.")) {
                    break;
                }
                for (Field f : c.getDeclaredFields()) {
                    Class<?> t = f.getType();
                    boolean simple = t.isPrimitive() || t.isEnum() || t == String.class || Number.class.isAssignableFrom(t) || t == Boolean.class;
                    if (!Modifier.isStatic(f.getModifiers()) && simple && open(f)) {
                        out.add(f);
                        if (out.size() >= MAX_NESTED) {
                            break;
                        }
                    }
                }
            }
            return out.toArray(new Field[0]);
        }
    };

    private StateProbe() {
    }

    private static boolean open(Field f) {
        try {
            f.setAccessible(true);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Helper objects worth looking into: plain mod or game classes, not JDK, collections, world or registry objects. */
    private static boolean descend(Class<?> c) {
        String n = c.getName();
        if (c.isArray() || c.isEnum() || c.isInterface() || n.startsWith("java.") || n.startsWith("javax.") || n.startsWith("jdk.")
                || n.startsWith("sun.") || n.startsWith("com.google.") || n.startsWith("it.unimi.") || n.startsWith("com.mojang.serialization.")) {
            return false;
        }
        return !(BlockEntity.class.isAssignableFrom(c) || net.minecraft.world.level.Level.class.isAssignableFrom(c)
                || net.minecraft.world.entity.Entity.class.isAssignableFrom(c) || net.minecraft.world.level.block.state.BlockState.class.isAssignableFrom(c)
                || net.minecraft.core.Holder.class.isAssignableFrom(c) || net.minecraft.network.chat.Component.class.isAssignableFrom(c)
                || net.minecraft.world.item.Item.class.isAssignableFrom(c) || net.minecraft.world.level.block.Block.class.isAssignableFrom(c));
    }

    /** Current values, one per own field. */
    static long[] read(BlockEntity be, long[] reuse) {
        Acc[] fields = OWN_ACC.get(be.getClass());
        long[] out = reuse != null && reuse.length == fields.length ? reuse : new long[fields.length];
        for (int i = 0; i < fields.length; i++) {
            out[i] = fields[i].read(be);
        }
        return out;
    }

    /** Index of the first unmasked field whose value differs from {@code stored}, or -1. */
    static int firstChange(BlockEntity be, long[] stored, boolean[] masked) {
        Acc[] fields = OWN_ACC.get(be.getClass());
        if (stored == null || stored.length != fields.length) {
            return fields.length == 0 ? -1 : 0;
        }
        for (int i = 0; i < fields.length; i++) {
            if ((masked == null || !masked[i]) && fields[i].read(be) != stored[i]) {
                return i;
            }
        }
        return -1;
    }

    static String fieldName(BlockEntity be, int i) {
        Field[] fields = OWN.get(be.getClass());
        return i >= 0 && i < fields.length ? fields[i].getDeclaringClass().getSimpleName() + "." + fields[i].getName() : "?";
    }

    private static long value(Field f, Object owner) {
        try {
            Class<?> t = f.getType();
            if (t.isPrimitive()) {
                if (t == int.class) {
                    return f.getInt(owner);
                } else if (t == float.class) {
                    return Float.floatToRawIntBits(f.getFloat(owner));
                } else if (t == boolean.class) {
                    return f.getBoolean(owner) ? 1 : 0;
                } else if (t == long.class) {
                    return f.getLong(owner);
                } else if (t == double.class) {
                    return Double.doubleToRawLongBits(f.getDouble(owner));
                } else if (t == byte.class) {
                    return f.getByte(owner);
                } else if (t == short.class) {
                    return f.getShort(owner);
                } else {
                    return f.getChar(owner);
                }
            }
            return object(f.get(owner), true);
        } catch (Throwable e) {
            return 0;
        }
    }

    private static long object(Object v, boolean deep) {
        if (v == null) {
            return 0;
        }
        if (v instanceof Enum<?> e) {
            return e.ordinal() + 1L;
        }
        if (v instanceof String || v instanceof Number || v instanceof Boolean || v instanceof Character) {
            return v.hashCode();
        }
        if (v instanceof ItemStack s) {
            return Stream.mix(Stream.mix(System.identityHashCode(s), s.getCount()), System.identityHashCode(s.getItem()));
        }
        long h = System.identityHashCode(v);
        if (!deep) {
            return h;
        }
        if (v instanceof Collection<?> c) {
            h = Stream.mix(h, c.size());
            int n = 0;
            if (c instanceof List<?> l) {
                for (int i = 0; i < Math.min(l.size(), MAX_ELEMENTS); i++) {
                    h = Stream.mix(h, object(l.get(i), false));
                }
            } else {
                for (Object o : c) {
                    if (n++ >= MAX_ELEMENTS) {
                        break;
                    }
                    h = Stream.mix(h, object(o, false));
                }
            }
            return h;
        }
        if (v instanceof Map<?, ?> m) {
            return Stream.mix(h, m.size());
        }
        Class<?> c = v.getClass();
        if (c.isArray()) {
            if (v instanceof int[] a) {
                return Stream.mix(h, a.length <= 256 ? Arrays.hashCode(a) : a.length);
            } else if (v instanceof float[] a) {
                return Stream.mix(h, a.length <= 256 ? Arrays.hashCode(a) : a.length);
            } else if (v instanceof byte[] a) {
                return Stream.mix(h, a.length <= 256 ? Arrays.hashCode(a) : a.length);
            } else if (v instanceof long[] a) {
                return Stream.mix(h, a.length <= 256 ? Arrays.hashCode(a) : a.length);
            } else if (v instanceof boolean[] a) {
                return Stream.mix(h, a.length <= 256 ? Arrays.hashCode(a) : a.length);
            } else if (v instanceof Object[] a) {
                h = Stream.mix(h, a.length);
                for (int i = 0; i < Math.min(a.length, MAX_ELEMENTS); i++) {
                    h = Stream.mix(h, object(a[i], false));
                }
            }
            return h;
        }
        for (Acc a : NESTED_ACC.get(c)) {
            h = Stream.mix(h, a.read(v));
        }
        return h;
    }
}
