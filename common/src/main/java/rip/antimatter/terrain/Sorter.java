package rip.antimatter.terrain;

import rip.antimatter.core.Mem;

import java.util.Arrays;

/** Sorts faces by the distance of their middle, far ones first; equally far ones keep their order. */
public final class Sorter {
    private static final ThreadLocal<int[][]> SPACE = new ThreadLocal<int[][]>() {
        @Override protected int[][] initialValue() { return new int[][]{new int[1 << 13], new int[1 << 13]}; }
    };

    private Sorter() {
    }

    /** address: vertices of size ints each, four per face, position first. */
    public static void sort(long address, int faces, int size, float x, float y, float z) {
        if (faces < 2) return;
        int face = size * 4, n = faces * face;
        int[][] s = SPACE.get();
        if (s[0].length < n) {
            s[0] = new int[n + n / 2];
            s[1] = new int[n + n / 2];
        }
        int[] v = s[0], o = s[1];
        Mem.copy(address, v, 0, n);
        long[] key = new long[faces];
        boolean sorted = true;
        for (int i = 0; i < faces; i++) {
            int a = i * face, b = a + size, c = b + size, d = c + size;
            float dx = (f(v[a]) + f(v[b]) + f(v[c]) + f(v[d])) * .25F - x, dy = (f(v[a + 1]) + f(v[b + 1]) + f(v[c + 1]) + f(v[d + 1])) * .25F - y, dz = (f(v[a + 2]) + f(v[b + 2]) + f(v[c + 2]) + f(v[d + 2])) * .25F - z;
            // squares are never negative, so their bits are in the order of their size
            key[i] = (long) ~Float.floatToIntBits(dx * dx + dy * dy + dz * dz) << 32 | i;
            sorted &= i == 0 || key[i] >= key[i - 1];
        }
        if (sorted) return;
        if (faces >= 1024 && rip.antimatter.core.Feature.SORT_RADIX.on()) radix(key);
        else Arrays.sort(key);
        for (int i = 0; i < faces; i++) System.arraycopy(v, (int) key[i] * face, o, i * face, face);
        Mem.copy(o, 0, address, n);
    }

    /** Stable low-to-high passes on the complemented distance. Input order breaks ties. */
    public static void radix(long[] keys) {
        int[] buckets = new int[256];
        long[] from = keys, to = new long[keys.length];
        for (int shift=32;shift<64;shift+=8) {
            Arrays.fill(buckets,0);
            int sign = shift==56 ? 128 : 0;
            for (long v:from) buckets[((int)(v>>>shift)&255)^sign]++;
            int start = 0;
            for (int i=0; i<256; i++) {
                int n = buckets[i];
                buckets[i]=start;
                start+=n;
            }
            for (long v:from) to[buckets[((int)(v>>>shift)&255)^sign]++] = v;
            long[] swap=from; from=to; to=swap;
        }
    }

    private static float f(int bits) { return Float.intBitsToFloat(bits); }
}
