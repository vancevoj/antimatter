package ee.vance.antimatter.gl;

/**
 * Scratch vertices belong to a draw, not to a position in the batch list. A large draw
 * can occur at a different position on every frame. Pool its storage separately so that
 * drawing one large object never grows every idle batch to the size of that object.
 * Render thread only. The stream has copied all the words before they are returned.
 */
final class VertexPool {
    private static final int MIN = 8, MAX = 20;
    private final int[][][] bins = new int[MAX + 1][][];
    private final int[] sizes = new int[MAX + 1];
    private int retained;
    private long allocated;

    VertexPool() {
        // At most 2 MiB per size and one 4 MiB array, 28 MiB in all.
        for (int shift = MIN; shift <= MAX; shift++)
            bins[shift] = new int[1 << Math.max(0, 19 - shift)][];
    }

    int[] grow(int[] old, int used, int need) {
        int shift = Math.max(MIN, 32 - Integer.numberOfLeadingZeros(Math.max(1, need) - 1));
        int[] array;
        if (shift <= MAX && sizes[shift] != 0) {
            int index = --sizes[shift];
            array = bins[shift][index];
            bins[shift][index] = null;
            retained -= array.length;
        } else {
            // A very large draw may keep appending until the early flush. Grow it
            // geometrically too, and keep none of its oversize arrays afterwards.
            int size = shift <= MAX ? 1 << shift : Math.max(need, old == null ? 0 : old.length * 2);
            array = new int[size];
            allocated += array.length;
        }
        if (old != null) {
            System.arraycopy(old, 0, array, 0, used);
            release(old);
        }
        return array;
    }

    void release(int[] array) {
        if (array.length > 1 << MAX) return;
        int shift = Integer.numberOfTrailingZeros(array.length);
        if (sizes[shift] == bins[shift].length) return;
        bins[shift][sizes[shift]++] = array;
        retained += array.length;
    }

    int retainedKiB() { return retained / 256; }
    long allocatedKiB() { return allocated / 256; }
}
