package ee.vance.antimatter.fx;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/** Prints merge sort vs radix sort time for typical sorted-buffer sizes (CPU-side evidence, same JVM). */
class RadixSortTimingTest {
    @Test
    void timing() {
        Random r = new Random(7);
        for (int n : new int[]{256, 1024, 4000, 40000}) {
            float[] d = new float[n];
            for (int i = 0; i < n; i++) {
                d[i] = r.nextFloat() * 4096.0F;
            }
            int reps = Math.max(20, 2_000_000 / n);
            long tm = 0;
            long tr = 0;
            for (int warm = 0; warm < 2; warm++) {
                long t0 = System.nanoTime();
                for (int k = 0; k < reps; k++) {
                    RadixSort.mergeSortDescending(d);
                }
                long t1 = System.nanoTime();
                for (int k = 0; k < reps; k++) {
                    RadixSort.sortDescending(d);
                }
                long t2 = System.nanoTime();
                tm = t1 - t0;
                tr = t2 - t1;
            }
            assertArrayEquals(RadixSort.mergeSortDescending(d), RadixSort.sortDescending(d));
            System.out.printf(java.util.Locale.ROOT, "RADIX n=%d merge %.1f us radix %.1f us (%.1fx)%n", n, tm / 1e3 / reps, tr / 1e3 / reps, (double) tm / tr);
        }
    }
}
