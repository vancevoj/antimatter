package ee.vance.antimatter.memory;

import it.unimi.dsi.fastutil.objects.Reference2ObjectArrayMap;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Equal insides of block state data, shared while loading.
 *
 * <ul>
 * <li>Every state's property map (a Reference2ObjectArrayMap) holds a key array and a value array. All states of a
 * definition have the same key array content, and blocks of one kind (all stairs, all slabs) have the same value
 * tuples, so 400 k states hold a few thousand distinct arrays. The map objects keep their identity; only the arrays
 * are shared. Vanilla never writes to a state's map after the definition is built (neighbour maps are copies).</li>
 * <li>Every state's cache holds a face sturdiness array (18 booleans) and an occlusion shape array (6 shapes), with
 * a handful of distinct contents. They are written only inside the cache's constructor.</li>
 * </ul>
 * Arrays compare by content (references by identity), so a shared array is equal element for element to the one it
 * replaces. The tables exist only inside load windows (startup, reloads, world join, when states and caches are made).
 */
public final class StateShare {
    private static HashMap<Key, Object[]> refs;
    private static HashMap<Key, boolean[]> bools;
    private static HashMap<CacheKey, Object> caches;
    private static java.util.IdentityHashMap<Object, Object[]> faces;
    private static final AtomicLong FACES = new AtomicLong(), FACES_SHARED = new AtomicLong();
    private static java.lang.reflect.Field[] cacheFields;
    private static long[] cacheOffsets;
    private static final AtomicLong CACHES = new AtomicLong(), CACHES_SHARED = new AtomicLong();
    private static final AtomicLong SHARED = new AtomicLong(), SEEN = new AtomicLong(), BYTES = new AtomicLong();
    private static long keyOff = -1, valueOff = -1;

    static {
        LoadWindow.onAllClosed(StateShare::drop);
    }

    private StateShare() {
    }

    private static synchronized void drop() {
        refs = null;
        bools = null;
        caches = null;
        faces = null;
    }

    /**
     * A face slice of an occlusion shape, made once per shape and side. {@code Shapes.getFaceShape} returns block() or
     * empty() constants or a new SliceShape of the shape: a pure function of the shape object and the side, so states
     * whose occlusion shape is the same object get the same slice (vanilla made 1.4 M slices on the pack, six per
     * state). Slices are immutable shapes; vanilla compares shapes only with the block() and empty() constants, which
     * are returned unchanged.
     */
    public static synchronized Object face(Object shape, int side, java.util.function.Supplier<Object> make) {
        if (shape == null || !LoadWindow.any()) {
            return make.get();
        }
        if (faces == null) {
            faces = new java.util.IdentityHashMap<>(1 << 14);
        }
        Object[] f = faces.computeIfAbsent(shape, k -> new Object[6]);
        FACES.incrementAndGet();
        Object r = f[side];
        if (r == null) {
            r = make.get();
            f[side] = r;
        } else {
            FACES_SHARED.incrementAndGet();
        }
        return r;
    }

    private static long stateCacheOff = -1;

    /** Points a block state's cache field (package-private type) at the shared cache with the same content. */
    public static void shareCache(Object state) throws Exception {
        if (stateCacheOff < 0) {
            Class<?> base = net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase.class;
            for (java.lang.reflect.Field f : base.getDeclaredFields()) {
                if (f.getType().getDeclaringClass() == base && !java.lang.reflect.Modifier.isStatic(f.getModifiers())
                        && java.util.Arrays.stream(f.getType().getDeclaredFields()).anyMatch(a -> a.getType() == boolean[].class)) {
                    stateCacheOff = Internals.U.objectFieldOffset(f);
                    break;
                }
            }
            if (stateCacheOff < 0) return;
        }
        Object c = Internals.U.getObject(state, stateCacheOff);
        if (c != null) {
            Object s = cache(c);
            if (s != c) {
                Internals.U.putObject(state, stateCacheOff, s);
            }
        }
    }

    /**
     * One state cache object per content. A state's cache is private to BlockStateBase, immutable once built (every
     * field final, arrays shared above), and read only through the state; states with equal caches (all plain full
     * blocks, all slabs of a shape) can hold the same object. Equal means every instance field of the cache's class
     * (also fields other mods add): primitives by value, arrays by content, other references by identity.
     */
    public static synchronized Object cache(Object c) throws Exception {
        if (c == null || !LoadWindow.any()) {
            return c;
        }
        if (cacheFields == null) {
            java.util.List<java.lang.reflect.Field> fs = new java.util.ArrayList<>();
            for (Class<?> k = c.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
                for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                        fs.add(f);
                    }
                }
            }
            cacheFields = fs.toArray(new java.lang.reflect.Field[0]);
            cacheOffsets = new long[cacheFields.length];
            for (int i = 0; i < cacheFields.length; i++) {
                cacheOffsets[i] = Internals.U.objectFieldOffset(cacheFields[i]);
            }
        }
        if (caches == null) {
            caches = new HashMap<>(1 << 14);
        }
        CACHES.incrementAndGet();
        Object prev = caches.putIfAbsent(new CacheKey(c), c);
        if (prev == null || prev.getClass() != c.getClass()) {
            return c;
        }
        CACHES_SHARED.incrementAndGet();
        BYTES.addAndGet(Internals.U.objectFieldOffset(cacheFields[cacheFields.length - 1]) + 8);
        return prev;
    }

    /** Every instance field of a cache object read once: primitives boxed, arrays wrapped by content, references by identity. */
    private static final class CacheKey {
        private final Object[] parts;
        private final int h;

        CacheKey(Object c) {
            Object[] p = new Object[cacheFields.length];
            int x = c.getClass().hashCode();
            for (int i = 0; i < p.length; i++) {
                Class<?> t = cacheFields[i].getType();
                long o = cacheOffsets[i];
                Object v;
                if (t == boolean.class) {
                    v = Internals.U.getBoolean(c, o);
                } else if (t == int.class) {
                    v = Internals.U.getInt(c, o);
                } else if (t == long.class) {
                    v = Internals.U.getLong(c, o);
                } else if (t == float.class) {
                    v = Float.floatToRawIntBits(Internals.U.getFloat(c, o));
                } else if (t == double.class) {
                    v = Double.doubleToRawLongBits(Internals.U.getDouble(c, o));
                } else if (t == byte.class) {
                    v = Internals.U.getByte(c, o);
                } else if (t == short.class) {
                    v = Internals.U.getShort(c, o);
                } else if (t == char.class) {
                    v = Internals.U.getChar(c, o);
                } else {
                    Object r = Internals.U.getObject(c, o);
                    v = r instanceof boolean[] b ? new Key(b) : r instanceof Object[] a ? new Key(a) : new Ident(r);
                }
                p[i] = v;
                x = x * 31 + (v == null ? 0 : v.hashCode());
            }
            this.parts = p;
            this.h = x;
        }

        @Override
        public int hashCode() {
            return h;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof CacheKey k && k.h == h && Arrays.equals(k.parts, parts);
        }
    }

    /** A reference compared by identity (null included). */
    private record Ident(Object r) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Ident i && i.r == r;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(r);
        }
    }

    /** Shares the key and value arrays of a state's property map. */
    public static void values(Object map) throws Exception {
        if (!(map instanceof Reference2ObjectArrayMap<?, ?> m) || map.getClass() != Reference2ObjectArrayMap.class || !LoadWindow.any()) {
            return;
        }
        if (keyOff < 0) {
            keyOff = Internals.offset(Reference2ObjectArrayMap.class, "key");
            valueOff = Internals.offset(Reference2ObjectArrayMap.class, "value");
        }
        synchronized (StateShare.class) {
            Object[] k = (Object[]) Internals.U.getObject(m, keyOff);
            Object[] v = (Object[]) Internals.U.getObject(m, valueOff);
            // only exactly sized arrays (a map that was built with spare room might still grow in place)
            if (k == null || v == null || k.length != m.size() || v.length != m.size()) {
                return;
            }
            Object[] k2 = ref(k), v2 = ref(v);
            if (k2 != k) {
                Internals.U.putObject(m, keyOff, k2);
            }
            if (v2 != v) {
                Internals.U.putObject(m, valueOff, v2);
            }
        }
    }

    /** One array per content (references compared by identity). */
    public static synchronized Object[] ref(Object[] a) {
        if (a == null || !LoadWindow.any()) {
            return a;
        }
        if (refs == null) {
            refs = new HashMap<>(1 << 14);
        }
        SEEN.incrementAndGet();
        Object[] c = refs.putIfAbsent(new Key(a), a);
        if (c == null || c.getClass() != a.getClass()) {
            return a;
        }
        SHARED.incrementAndGet();
        BYTES.addAndGet(16 + 4L * a.length);
        return c;
    }

    public static synchronized boolean[] bool(boolean[] a) {
        if (a == null || !LoadWindow.any()) {
            return a;
        }
        if (bools == null) {
            bools = new HashMap<>();
        }
        SEEN.incrementAndGet();
        boolean[] c = bools.putIfAbsent(new Key(a), a);
        if (c == null) {
            return a;
        }
        SHARED.incrementAndGet();
        BYTES.addAndGet((16 + a.length + 7) & ~7L);
        return c;
    }

    /** Array content key: primitive content or reference identity per element. */
    private static final class Key {
        private final Object a;
        private final int h;

        Key(Object[] a) {
            this.a = a;
            int x = a.getClass().hashCode();
            for (Object o : a) {
                x = x * 31 + System.identityHashCode(o);
            }
            this.h = x;
        }

        Key(boolean[] a) {
            this.a = a;
            this.h = Arrays.hashCode(a);
        }

        @Override
        public int hashCode() {
            return h;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key k) || k.h != h) {
                return false;
            }
            if (a instanceof boolean[] x && k.a instanceof boolean[] y) {
                return Arrays.equals(x, y);
            }
            if (a instanceof Object[] x && k.a instanceof Object[] y && x.getClass() == y.getClass() && x.length == y.length) {
                for (int i = 0; i < x.length; i++) {
                    if (x[i] != y[i]) {
                        return false;
                    }
                }
                return true;
            }
            return false;
        }
    }

    public static String line() {
        return String.format(Locale.ROOT, "State data: %d of %d arrays shared, %d of %d state caches shared, %d of %d occlusion face slices shared (%.1f MB in arrays and caches)",
                SHARED.get(), SEEN.get(), CACHES_SHARED.get(), CACHES.get(), FACES_SHARED.get(), FACES.get(), BYTES.get() / 1e6);
    }
}
