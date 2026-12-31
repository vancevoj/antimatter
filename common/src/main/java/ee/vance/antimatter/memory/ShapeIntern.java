package ee.vance.antimatter.memory;

import ee.vance.antimatter.mixin.memshapes.BitSetDiscreteVoxelShapeAccessor;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Canonical coordinate lists and voxel grids for shapes made while loading (see {@link LoadWindow}).
 *
 * <p>Equality is exact: coordinates bit for bit (so 0.0 and -0.0 stay apart), grids by size, bounds and every voxel.
 * Only the exact vanilla classes are shared ({@code DoubleArrayList}, {@code BitSetDiscreteVoxelShape}); views
 * ({@code OffsetDoubleList}, {@code SubShape}), ranges and mod subclasses are left alone. A list whose array is
 * longer than its size (merger output) is shared as a trimmed copy with the same contents.
 */
public final class ShapeIntern {
    private static volatile ConcurrentHashMap<Doubles, DoubleArrayList> lists = new ConcurrentHashMap<>(1 << 12);
    private static volatile ConcurrentHashMap<Voxels, DiscreteVoxelShape> grids = new ConcurrentHashMap<>(1 << 12);
    private static final LongAdder LISTS_SHARED = new LongAdder(), GRIDS_SHARED = new LongAdder();
    private static long distinctLists, distinctGrids;

    static {
        LoadWindow.onLoadingClosed(() -> {
            synchronized (ShapeIntern.class) {
                if (lists != null) {
                    distinctLists += lists.size();
                    distinctGrids += grids.size();
                }
                lists = null;
                grids = null;
            }
        });
    }

    private ShapeIntern() {
    }

    private static synchronized void reopen() {
        if (lists == null && LoadWindow.loading()) {
            lists = new ConcurrentHashMap<>(1 << 12);
            grids = new ConcurrentHashMap<>(1 << 12);
        }
    }

    public static DoubleList list(DoubleList l) {
        if (l.getClass() != DoubleArrayList.class) {
            return l;
        }
        ConcurrentHashMap<Doubles, DoubleArrayList> m = lists;
        if (m == null) {
            reopen();
            m = lists;
            if (m == null) {
                return l;
            }
        }
        DoubleArrayList d = (DoubleArrayList) l;
        double[] a = d.elements();
        int n = d.size();
        DoubleArrayList c = m.get(new Doubles(a, n));
        if (c != null) {
            if (c != d) {
                LISTS_SHARED.increment();
            }
            return c;
        }
        DoubleArrayList canon = n == a.length ? d : DoubleArrayList.wrap(Arrays.copyOf(a, n));
        c = m.putIfAbsent(new Doubles(canon.elements(), n), canon);
        if (c != null) {
            LISTS_SHARED.increment();
            return c;
        }
        return canon;
    }

    public static DiscreteVoxelShape voxels(DiscreteVoxelShape s) {
        if (s == null || s.getClass() != BitSetDiscreteVoxelShape.class) {
            return s;
        }
        ConcurrentHashMap<Voxels, DiscreteVoxelShape> m = grids;
        if (m == null) {
            return s;
        }
        Voxels k = Voxels.of(s);
        DiscreteVoxelShape c = m.putIfAbsent(k, s);
        if (c == null) {
            return s;
        }
        if (c != s) {
            GRIDS_SHARED.increment();
        }
        return c;
    }

    public static String line() {
        return String.format(Locale.ROOT, "Shapes: %d coordinate lists and %d voxel grids now shared (%d and %d distinct)",
                LISTS_SHARED.sum(), GRIDS_SHARED.sum(), distinctLists, distinctGrids);
    }

    /** Exact content key of the first {@code n} values. */
    private record Doubles(double[] a, int n, int hash) {
        Doubles(double[] a, int n) {
            this(a, n, hashOf(a, n));
        }

        private static int hashOf(double[] a, int n) {
            int h = n;
            for (int i = 0; i < n; i++) {
                long b = Double.doubleToRawLongBits(a[i]);
                h = 31 * h + (int) (b ^ (b >>> 32));
            }
            return h;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Doubles d) || d.n != n || d.hash != hash) {
                return false;
            }
            for (int i = 0; i < n; i++) {
                if (Double.doubleToRawLongBits(a[i]) != Double.doubleToRawLongBits(d.a[i])) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    /** Size, bounds and voxels of a bit set grid; the words are a snapshot, the grid is complete when its shape is built. */
    private record Voxels(int x, int y, int z, int x0, int y0, int z0, int x1, int y1, int z1, long[] words, int hash) {
        static Voxels of(DiscreteVoxelShape s) {
            BitSetDiscreteVoxelShapeAccessor a = (BitSetDiscreteVoxelShapeAccessor) s;
            BitSet bits = a.antimatter$storage();
            long[] w = bits.toLongArray();
            int h = Arrays.hashCode(new int[]{s.getXSize(), s.getYSize(), s.getZSize(), a.antimatter$xMin(), a.antimatter$yMin(),
                    a.antimatter$zMin(), a.antimatter$xMax(), a.antimatter$yMax(), a.antimatter$zMax()}) * 31 + Arrays.hashCode(w);
            return new Voxels(s.getXSize(), s.getYSize(), s.getZSize(), a.antimatter$xMin(), a.antimatter$yMin(), a.antimatter$zMin(),
                    a.antimatter$xMax(), a.antimatter$yMax(), a.antimatter$zMax(), w, h);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Voxels v && v.hash == hash && v.x == x && v.y == y && v.z == z && v.x0 == x0 && v.y0 == y0
                    && v.z0 == z0 && v.x1 == x1 && v.y1 == y1 && v.z1 == z1 && Arrays.equals(v.words, words);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }
}
