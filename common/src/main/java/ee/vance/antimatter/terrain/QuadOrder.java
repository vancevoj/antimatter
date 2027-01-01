package ee.vance.antimatter.terrain;

/** 1.7.10 uses a priority queue for translucent quads. Equal distances must follow its
 * heap order too. Only the resulting vertex state needs a new array on each call. */
public final class QuadOrder {
    private long[] heap = new long[256];

    private static float center(int[] data, int i, float eye) {
        // This client subtracts the eye before averaging. Changing that order loses bits at long range.
        return ((Float.intBitsToFloat(data[i]) - eye) + (Float.intBitsToFloat(data[i + 8]) - eye)
                + (Float.intBitsToFloat(data[i + 16]) - eye) + (Float.intBitsToFloat(data[i + 24]) - eye)) * .25F;
    }

    public int[] sorted(int[] data, int words, float x, float y, float z) {
        int size = words / 32;
        if (heap.length < size) heap = new long[size + size / 2];
        long[] q = heap;
        for (int i = 0; i < size; i++) {
            int p = i * 32;
            float dx = center(data, p, x), dy = center(data, p + 1, y), dz = center(data, p + 2, z);
            // Nonnegative floats, including canonical NaN, are ordered by their bits.
            long key = Float.floatToIntBits(dx * dx + dy * dy + dz * dz);
            int hole = i;
            while (hole > 0) {
                int parent = (hole - 1) >>> 1;
                if ((q[parent] >>> 32) >= key) break;
                q[hole] = q[parent];
                hole = parent;
            }
            q[hole] = key << 32 | p;
        }

        int[] result = new int[words];
        for (int out = 0; size > 0; out += 32) {
            System.arraycopy(data, (int)q[0], result, out, 32);
            long tail = q[--size];
            int hole = 0;
            while (hole < size / 2) {
                int child = 2 * hole + 1;
                if (child + 1 < size && (q[child] >>> 32) < (q[child + 1] >>> 32)) child++;
                if ((tail >>> 32) >= (q[child] >>> 32)) break;
                q[hole] = q[child];
                hole = child;
            }
            q[hole] = tail;
        }
        return result;
    }
}
