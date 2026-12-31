package ee.vance.antimatter.fx;

import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import org.joml.Vector3f;

import java.util.Arrays;

/**
 * Blended faces sorted by distance ({@code render.sortRadix}). The game sorts the numbers of the faces with a merge
 * sort that asks a comparator for every step. Here the distance and the number of a face go into one long, so plain
 * number sorting gives the same order: far to near, equal ones as they came. Big lists take a radix sort.
 */
public final class RadixSort {
    private static final int BIG = 1024;
    private static volatile int checksLeft = 64;
    private static final ThreadLocal<int[][]> SCRATCH = ThreadLocal.withInitial(() -> new int[][]{new int[0], new int[0], new int[0], new int[2048]});

    private RadixSort() {
    }

    /** The game's sorting with a faster one in front of it, over the same distances. */
    public static VertexSorting wrap(VertexSorting.DistanceFunction fn, VertexSorting game) {
        return points -> {
            if (!Feature.SORT_RADIX.on()) return game.sort(points);
            try {
                int[] out = sort(points, fn);
                if (checksLeft > 0) check(out, game.sort(points));
                return out;
            } catch (Throwable t) {
                Guard.fail(Feature.SORT_RADIX, t);
                return game.sort(points);
            }
        };
    }

    private static int[] sort(CompactVectorArray points, VertexSorting.DistanceFunction fn) {
        int n = points.size();
        Vector3f at = new Vector3f();
        if (n >= BIG) {
            float[] d = new float[n];
            for (int i = 0; i < n; i++) d[i] = fn.apply(points.get(i, at));
            return sortDescending(d);
        }
        long[] key = new long[n];
        for (int i = 0; i < n; i++) {
            int b = Float.floatToIntBits(fn.apply(points.get(i, at)));
            int signed = b >= 0 ? b : b ^ 0x7FFFFFFF; // signed int order = Float.compare order
            key[i] = (long) ~signed << 32 | i; // ascending = float descending, then by number
        }
        Arrays.sort(key);
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = (int) key[i];
        return out;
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

    private static void check(int[] ours, int[] game) {
        checksLeft--;
        if (!Arrays.equals(ours, game)) Guard.disable(Feature.SORT_RADIX, "order differs from the game's");
        else if (checksLeft == 0) ee.vance.antimatter.core.Log.info("Quad sorting: first 64 sorts matched the game's order exactly");
    }
}
