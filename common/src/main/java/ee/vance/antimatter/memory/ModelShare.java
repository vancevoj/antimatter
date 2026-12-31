package ee.vance.antimatter.memory;

import net.minecraft.client.renderer.block.model.BakedQuad;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Baked model insides, made while loading.
 *
 * <ul>
 * <li>Equal quad vertex arrays become one array: the same face baked for a block and for its item, rotations that
 * land on the same vertices, the same model reused by several blocks. Only quads of exactly BakedQuad, only arrays
 * that went into a finished model (the model builder's quads are complete), only while loading.</li>
 * <li>The model's face lists (plain ArrayLists the builder grew to capacity 10) are trimmed to their size: the same
 * list object with the same quads in the same order.</li>
 * </ul>
 * Nothing in vanilla or NeoForge writes to a baked quad's vertices; FerriteCore shared them the same way.
 */
public final class ModelShare {
    private static HashMap<VKey, int[]> verts;
    /**
     * mem.lazyModels: models baked on first use after loading also share vertex arrays and trim their face lists,
     * through a table of their own that lives as long as lazy bakes happen (the loading table is dropped when loading
     * ends). Only threads inside a lazy bake use it.
     */
    private static HashMap<VKey, int[]> lazyVerts;
    private static final ThreadLocal<Boolean> LAZY_BAKE = new ThreadLocal<>();
    private static HashMap<String, String> variants;
    private static final AtomicLong VARIANTS = new AtomicLong(), VARIANTS_SHARED = new AtomicLong();
    private static final AtomicLong QUADS = new AtomicLong(), SHARED = new AtomicLong(), SHARED_BYTES = new AtomicLong(),
            TRIMMED = new AtomicLong(), TRIM_BYTES = new AtomicLong();

    static {
        LoadWindow.onAllClosed(ModelShare::drop);
    }

    private ModelShare() {
    }

    private static synchronized void drop() {
        verts = null;
        variants = null;
    }

    /**
     * One copy of each model variant string ("facing=north,half=bottom"): vanilla builds a new one for every block
     * state's model location, and blocks of one kind repeat the same few. Strings are immutable; only identity changes.
     */
    public static synchronized String variant(String s) {
        if (s == null || !LoadWindow.any()) {
            return s;
        }
        if (variants == null) {
            variants = new HashMap<>(1 << 14);
        }
        VARIANTS.incrementAndGet();
        String c = variants.putIfAbsent(s, s);
        if (c == null) {
            return s;
        }
        VARIANTS_SHARED.incrementAndGet();
        return c;
    }

    public static boolean inLazyBake() {
        return LAZY_BAKE.get() != null;
    }

    /** A lazy bake starts (true) or ends (false) on this thread; nested bakes restore the outer value. */
    public static void lazyBake(boolean on) {
        if (on) {
            LAZY_BAKE.set(Boolean.TRUE);
        } else {
            LAZY_BAKE.remove();
        }
    }

    public interface QuadSlot {
        void antimatter$vertices(int[] v);

        /** The field itself: sharing an array is not a use of the quad's sprite (getVertices would count as one for render.animTex). */
        int[] antimatter$rawVertices();
    }

    /** One model's face list: trims it and shares its quads' vertex arrays. */
    public static void list(List<BakedQuad> quads) {
        if (quads == null || !LoadWindow.any() && LAZY_BAKE.get() == null) {
            return;
        }
        if (quads.getClass() == ArrayList.class) {
            int slack = slack((ArrayList<?>) quads);
            if (slack > 0) {
                ((ArrayList<?>) quads).trimToSize();
                TRIMMED.incrementAndGet();
                TRIM_BYTES.addAndGet(4L * slack);
            }
        }
        for (int i = 0, n = quads.size(); i < n; i++) {
            BakedQuad q = quads.get(i);
            if (q != null && q.getClass() == BakedQuad.class) {
                int[] v = ((QuadSlot) q).antimatter$rawVertices();
                int[] c = vertices(v);
                if (c != v) {
                    ((QuadSlot) q).antimatter$vertices(c);
                }
            }
        }
    }

    static synchronized int[] vertices(int[] v) {
        if (v == null) {
            return null;
        }
        HashMap<VKey, int[]> table;
        if (LoadWindow.any() || LAZY_BAKE.get() == null) {
            if (verts == null) {
                verts = new HashMap<>(1 << 16);
            }
            table = verts;
        } else {
            if (lazyVerts == null) {
                lazyVerts = new HashMap<>(1 << 12);
            }
            table = lazyVerts;
        }
        QUADS.incrementAndGet();
        int[] c = table.putIfAbsent(new VKey(v), v);
        if (c == null) {
            return v;
        }
        SHARED.incrementAndGet();
        SHARED_BYTES.addAndGet(16 + 4L * v.length);
        return c;
    }

    private static final java.lang.reflect.Field ELEMENT_DATA;

    static {
        java.lang.reflect.Field f = null;
        try {
            f = ArrayList.class.getDeclaredField("elementData");
        } catch (Throwable ignored) {
        }
        ELEMENT_DATA = f;
    }

    /** Spare slots of an ArrayList (read through Unsafe: java.util is not open to mods). */
    private static int slack(ArrayList<?> l) {
        try {
            Object[] a = (Object[]) Internals.U.getObject(l, Internals.U.objectFieldOffset(ELEMENT_DATA));
            return a.length - l.size();
        } catch (Throwable t) {
            return 0;
        }
    }

    private record VKey(int[] v, int h) {
        VKey(int[] v) {
            this(v, Arrays.hashCode(v));
        }

        @Override
        public int hashCode() {
            return h;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof VKey k && k.h == h && Arrays.equals(k.v, v);
        }
    }

    public static String line() {
        return String.format(Locale.ROOT, "Baked models: %d of %d quad vertex arrays shared (%.1f MB), %d face lists trimmed (%.1f MB), %d of %d model variant strings shared",
                SHARED.get(), QUADS.get(), SHARED_BYTES.get() / 1e6, TRIMMED.get(), TRIM_BYTES.get() / 1e6, VARIANTS_SHARED.get(), VARIANTS.get());
    }
}
