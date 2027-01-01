package ee.vance.antimatter.fx;

import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;

import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.ints.IntComparator;
import java.nio.ByteBuffer;
import java.util.Set;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

/**
 * Translucent quad sorting ({@code render.sortRadix}, T0). Every sorted buffer (text, translucent entities and block
 * entities, the translucent terrain resort) orders its quads with {@code VertexSorting.byDistance}: the distances are
 * computed, then {@code IntArrays.mergeSort} sorts the quad indices far to near through a comparator. Merge sort is
 * stable, so the result is fully defined: descending {@code Float.compare} order, ties in index order. An LSD radix
 * sort on the same keys (float bits mapped so integer order is {@code Float.compare} order, NaN canonical, -0.0 below
 * 0.0) is stable too, so it yields the identical permutation in linear time. Distances come from the same distance
 * function in the same order. Sorts under 1024 quads keep vanilla's merge sort (no faster there).
 */
public final class RadixSort {
    public static long radixSorts;
    public static long smallSorts;
    public static long quads;
    private static final int MIN = 1024; // below this vanilla's merge sort is about as fast (RadixSortTimingTest)
    private static int ready;
    private static final ThreadLocal<int[][]> SCRATCH = ThreadLocal.withInitial(() -> new int[][]{new int[0], new int[0], new int[0], new int[2048]});

    private RadixSort() {
    }

    /** Wraps vanilla's sorting: the same order from the same distances, sorted in linear time when on. */
    public static VertexSorting wrap(VertexSorting.DistanceFunction fn, VertexSorting vanilla) {
        return new Distance(fn, vanilla);
    }

    private record Distance(VertexSorting.DistanceFunction fn, VertexSorting vanilla) implements VertexSorting {
        @Override public int[] sort(Vector3f[] vectors) {
            if (vectors.length < MIN || !Feature.SORT_RADIX.on() || (ready <= 0 && !ready())) {
                smallSorts++;
                return vanilla.sort(vectors);
            }
            try {
                int n = vectors.length;
                float[] d = new float[n];
                for (int i = 0; i < n; i++) {
                    d[i] = fn.apply(vectors[i]);
                }
                radixSorts++;
                quads += n;
                int[] out = sortDescending(d);
                if (checksLeft > 0) {
                    check(out, vanilla.sort(vectors));
                }
                return out;
            } catch (Throwable t) {
                Guard.fail(Feature.SORT_RADIX, t);
                return vanilla.sort(vectors);
            }
        }
    }

    private static final ThreadLocal<Upload> UPLOAD = ThreadLocal.withInitial(Upload::new);
    public static long uploads, uploadQuads;

    /** A single upload does not need a vector for every quad after drawing.
     * Only the game's own built-in sorters can borrow this scratch vector.
     * A custom sorter may keep the input, and terrain needs centres for later sorts. */
    public static int[] upload(VertexSorting sorting, ByteBuffer vertices, int stride, int count) {
        if (count == 0 || count >= MIN || !(sorting instanceof Distance distance) ||
                (sorting != VertexSorting.DISTANCE_TO_ORIGIN && sorting != VertexSorting.ORTHOGRAPHIC_Z)
                || !Feature.SORT_RADIX.on() || ready <= 0 && !ready()) return null;
        Upload u = UPLOAD.get();
        long at = MemoryUtil.memAddress(vertices), third = stride * 2L;
        for (int i = 0; i < count; i++, at += 4L * stride) {
            u.point.set((MemoryUtil.memGetFloat(at) + MemoryUtil.memGetFloat(at + third)) / 2.0F,
                    (MemoryUtil.memGetFloat(at + 4) + MemoryUtil.memGetFloat(at + third + 4)) / 2.0F,
                    (MemoryUtil.memGetFloat(at + 8) + MemoryUtil.memGetFloat(at + third + 8)) / 2.0F);
            u.depth[i] = distance.fn.apply(u.point);
            u.order[i] = u.support[i] = i;
        }
        IntArrays.mergeSort(u.order, 0, count, u, u.support);
        uploads++;
        uploadQuads += count;
        return u.order;
    }

    private static final class Upload implements IntComparator {
        final float[] depth = new float[MIN];
        final int[] order = new int[MIN], support = new int[MIN];
        final Vector3f point = new Vector3f();

        @Override public int compare(int a, int b) {
            return Float.compare(depth[b], depth[a]);
        }
    }

    /**
     * Indices of {@code d} ordered as {@code IntArrays.mergeSort(identity, (a, b) -> Floats.compare(d[b], d[a]))}
     * orders them: descending, ties in index order.
     */
    public static int[] sortDescending(float[] d) {
        int n = d.length;
        int[][] s = SCRATCH.get();
        if (s[0].length < n) {
            s[0] = new int[n];
            s[1] = new int[n];
            s[2] = new int[n];
        }
        int[] key = s[0];
        int[] keyTmp = s[1];
        int[] idxTmp = s[2];
        int[] count = s[3];
        int[] idx = new int[n];
        for (int i = 0; i < n; i++) {
            int b = Float.floatToIntBits(d[i]); // canonical NaN, as Float.compare sees it
            int signed = b >= 0 ? b : b ^ 0x7FFFFFFF; // signed int order = Float.compare order
            key[i] = ~(signed ^ 0x80000000); // unsigned ascending = float descending
            idx[i] = i;
        }
        int[] k = key;
        int[] kt = keyTmp;
        int[] ix = idx;
        int[] it = idxTmp;
        for (int shift = 0; shift < 32; shift += 11) {
            int bits = Math.min(11, 32 - shift);
            int mask = (1 << bits) - 1;
            java.util.Arrays.fill(count, 0, mask + 1, 0);
            for (int i = 0; i < n; i++) {
                count[(k[i] >>> shift) & mask]++;
            }
            if (count[(k[0] >>> shift) & mask] == n) {
                continue; // every key has this digit: the pass would not move anything
            }
            int sum = 0;
            for (int b = 0; b <= mask; b++) {
                int c = count[b];
                count[b] = sum;
                sum += c;
            }
            for (int i = 0; i < n; i++) {
                int p = count[(k[i] >>> shift) & mask]++;
                kt[p] = k[i];
                it[p] = ix[i];
            }
            int[] t = k;
            k = kt;
            kt = t;
            t = ix;
            ix = it;
            it = t;
        }
        if (ix != idx) {
            System.arraycopy(ix, 0, idx, 0, n); // the result ended in the scratch array
        }
        return idx;
    }

    private static volatile int checksLeft = 64;
    public static long verified;
    public static long mismatches;

    private static void check(int[] ours, int[] ref) {
        checksLeft--;
        verified++;
        if (!java.util.Arrays.equals(ours, ref)) {
            mismatches++;
            Guard.disable(Feature.SORT_RADIX, "order differs from vanilla's merge sort");
        } else if (checksLeft == 0) {
            ee.vance.antimatter.core.Log.info("Radix quad sorting: first 64 sorts matched vanilla's order exactly");
        }
    }

    private static synchronized boolean ready() {
        if (ready != 0) {
            return ready > 0;
        }
        String own = Foreign.touchingAny(Set.of(), "com.mojang.blaze3d.vertex.VertexSorting");
        if (own != null) {
            ready = -1;
            Guard.disable(Feature.SORT_RADIX, "another mod changes vertex sorting (" + own + ")");
            return false;
        }
        ready = 1;
        return true;
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "radix quad sorting %s: %d sorts (%d quads), %d small sorts by merge sort, %d checked against vanilla, %d differed",
                Feature.SORT_RADIX.on() ? "on" : "off", radixSorts, quads, smallSorts, verified, mismatches);
    }
}
