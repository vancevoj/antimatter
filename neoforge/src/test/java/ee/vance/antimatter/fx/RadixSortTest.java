package ee.vance.antimatter.fx;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/** The radix sort must give exactly vanilla's stable merge sort permutation, NaN, signed zeros and ties included. */
class RadixSortTest {
    @Test
    void sameAsMergeSort() {
        Random r = new Random(20261215L);
        float[] special = {Float.NaN, Float.intBitsToFloat(0xFFC00001), Float.intBitsToFloat(0x7F800001), -0.0F, 0.0F,
                Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MIN_VALUE, -Float.MIN_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, 1.0F, -1.0F};
        for (int round = 0; round < 3000; round++) {
            int n = 1 + r.nextInt(round < 2000 ? 300 : 20000);
            float[] d = new float[n];
            int mode = round % 5;
            for (int i = 0; i < n; i++) {
                d[i] = switch (mode) {
                    case 0 -> r.nextFloat() * 400.0F;                       // plain distances
                    case 1 -> (float) r.nextInt(8);                          // many ties
                    case 2 -> special[r.nextInt(special.length)];            // special values
                    case 3 -> Float.intBitsToFloat(r.nextInt());             // any bit pattern
                    default -> (r.nextBoolean() ? -1 : 1) * r.nextFloat() * 1e-30F; // tiny, signed
                };
            }
            assertArrayEquals(RadixSort.mergeSortDescending(d), RadixSort.sortDescending(d), "round " + round + " mode " + mode + " n " + n);
        }
    }
}
