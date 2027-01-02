package rip.antimatter.terrain;

import java.util.Arrays;

/** Sort four bytes of distance, preserving the original offset in the low word. */
public final class Sorter {
    private Sorter() {}

    public static void radix(long[] keys) {
        radix(keys, keys.length, new long[keys.length], new int[256]);
    }

    static void radix(long[] keys, int size, long[] temp, int[] buckets) {
        long[] from = keys, to = temp;
        for (int shift = 32; shift < 64; shift += 8) {
            Arrays.fill(buckets, 0);
            int sign = shift == 56 ? 128 : 0;
            for (int i = 0; i < size; i++) buckets[((int)(from[i] >>> shift) & 255) ^ sign]++;
            int start = 0;
            for (int i = 0; i < 256; i++) {
                int count = buckets[i];
                buckets[i] = start;
                start += count;
            }
            for (int i = 0; i < size; i++) {
                long v = from[i];
                to[buckets[((int)(v >>> shift) & 255) ^ sign]++] = v;
            }
            long[] swap = from;
            from = to;
            to = swap;
        }
    }
}
