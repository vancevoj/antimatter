package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.core.Feature;
import it.unimi.dsi.fastutil.ints.IntArrays;
import org.joml.Vector3f;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Vanilla's translucent quad order, computed faster. Vanilla sorts quad centroids by squared distance to the camera,
 * farthest first, with a stable merge sort through a comparator ({@code VertexSorting.byDistance}). This computes the
 * same float keys with the same JOML call, then:
 * <ol>
 * <li>if the section's previous order is still the stable descending order of these keys (every neighbour pair
 * checked, see {@link SortMemo}), returns it unchanged: by uniqueness of the stable order it is vanilla's result;</li>
 * <li>else repairs the previous order by insertion sort under vanilla's total order (key descending, then index
 * ascending): a correct sort under a strict total order has exactly one result, so this is vanilla's permutation too.
 * It costs n plus the number of quads that changed places, so a small camera move is cheap; past 4 moves per quad it
 * gives up. Only below 768 quads: above, the radix sort is cheaper than a repair in flight (SortMemoTest.flightBench);</li>
 * <li>else orders the keys with a stable least-significant-digit radix sort on the float bits (from 768 quads; squared
 * distances are never negative, so their bit patterns order like the floats, and stability keeps equal distances in
 * index order exactly as the merge sort does), or below that with vanilla's own merge sort on the same keys.</li>
 * </ol>
 * Same permutation in every case. Each result is published to the section with the radius inside which it stays
 * vanilla's order (render thread skips resorts inside it).
 */
final class ExactSort implements VertexSorting {
    static final AtomicLong SORTS = new AtomicLong();
    static final AtomicLong REUSED = new AtomicLong();
    static final AtomicLong REPAIRED = new AtomicLong();
    static final AtomicLong NANOS = new AtomicLong();
    static final AtomicLong QUADS = new AtomicLong();
    static final AtomicLong CHECKED = new AtomicLong();
    static final AtomicLong MISMATCH = new AtomicLong();

    static void resetStats() {
        SORTS.set(0);
        REUSED.set(0);
        REPAIRED.set(0);
        NANOS.set(0);
        QUADS.set(0);
        CHECKED.set(0);
        MISMATCH.set(0);
    }

    private final Vector3f camera;
    private final SortedSection section;

    ExactSort(float x, float y, float z) {
        this(x, y, z, null);
    }

    ExactSort(float x, float y, float z, SortedSection section) {
        this.camera = new Vector3f(x, y, z);
        this.section = section;
    }

    @Override
    public int[] sort(Vector3f[] centroids) {
        long t0 = System.nanoTime();
        int n = centroids.length;
        float[] keys = new float[n];
        for (int i = 0; i < n; i++) {
            float d = camera.distanceSquared(centroids[i]);
            if (!(d >= 0f)) {
                // NaN (never from finite centroids): vanilla's own sort, no memo
                return VertexSorting.byDistance(camera).sort(centroids);
            }
            keys[i] = d;
        }
        int[] order = null;
        boolean memo = section != null && Feature.TERRAIN_SORT_SKIP.on();
        if (memo) {
            SortMemo last = section.antimatter$lastSort();
            if (last != null && last.centroids == centroids) {
                if (SortMemo.stillSorted(last.order, keys)) {
                    order = last.order;
                    REUSED.incrementAndGet();
                } else if (n < 768) {
                    order = repair(last.order, keys);
                    if (order != null) {
                        REPAIRED.incrementAndGet();
                    }
                }
            }
        }
        if (order == null) {
            order = n < 768 ? mergeSort(keys) : radixSort(keys);
        }
        if (memo) {
            try {
                section.antimatter$lastSort(SortMemo.of(centroids, order, camera.x, camera.y, camera.z));
            } catch (Throwable t) {
                ee.vance.antimatter.core.Guard.fail(Feature.TERRAIN_SORT_SKIP, t);
            }
        }
        SORTS.incrementAndGet();
        QUADS.addAndGet(n);
        NANOS.addAndGet(System.nanoTime() - t0);
        return order;
    }

    /** Insertion sort of a copy of {@code prev} under (key descending, index ascending); null past 4 n moves. */
    static int[] repair(int[] prev, float[] keys) {
        int n = prev.length;
        int[] order = prev.clone();
        long budget = 4L * n;
        for (int i = 1; i < n; i++) {
            int x = order[i];
            float kx = keys[x];
            int j = i - 1;
            while (j >= 0) {
                int y = order[j];
                float ky = keys[y];
                if (kx > ky || (kx == ky && x < y)) {
                    order[j + 1] = y;
                    j--;
                    if (--budget < 0) {
                        return null;
                    }
                } else {
                    break;
                }
            }
            order[j + 1] = x;
        }
        return order;
    }

    /** Vanilla's algorithm (fastutil stable merge sort, descending float compare) on precomputed keys. */
    private static int[] mergeSort(float[] keys) {
        int n = keys.length;
        int[] order = new int[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        IntArrays.mergeSort(order, (a, b) -> Float.compare(keys[b], keys[a]));
        return order;
    }

    private static int[] radixSort(float[] keys) {
        int n = keys.length;
        int[] order = new int[n];
        // descending distance = ascending of the inverted key
        int[] key = new int[n];
        for (int i = 0; i < n; i++) {
            key[i] = ~Float.floatToRawIntBits(keys[i]) & 0x7FFFFFFF;
            order[i] = i;
        }
        int[] tmp = new int[n];
        int[] count = new int[2048];
        // three passes of 11 bits cover the 31 key bits
        for (int shift = 0; shift < 33; shift += 11) {
            java.util.Arrays.fill(count, 0);
            for (int i = 0; i < n; i++) {
                count[(key[order[i]] >>> shift) & 2047]++;
            }
            int sum = 0;
            for (int b = 0; b < 2048; b++) {
                int c = count[b];
                count[b] = sum;
                sum += c;
            }
            for (int i = 0; i < n; i++) {
                int o = order[i];
                tmp[count[(key[o] >>> shift) & 2047]++] = o;
            }
            int[] t = order;
            order = tmp;
            tmp = t;
        }
        return order;
    }
}
