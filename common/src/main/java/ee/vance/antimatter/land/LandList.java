package ee.vance.antimatter.land;

import java.util.Arrays;

/** The runs of rectangles to draw in this frame, near to far. Runs that touch in the buffer become one. */
public final class LandList {
    /** One index list serves all draws, and its numbers have 16 bits: so many rectangles at most in one draw. */
    public static final int MOST = 1 << 14;
    public int[] first = new int[2048], count = new int[2048];
    public int size;
    public long rectangles;

    public void clear() {
        size = 0;
        rectangles = 0;
    }

    public void add(int from, int to) {
        rectangles += Math.max(0, to - from);
        while (from < to) {
            if (size > 0 && first[size - 1] + count[size - 1] == from && count[size - 1] + to - from <= MOST) {
                count[size - 1] += to - from;
                return;
            }
            if (size == first.length) {
                first = Arrays.copyOf(first, size * 2);
                count = Arrays.copyOf(count, size * 2);
            }
            int n = Math.min(MOST, to - from);
            first[size] = from;
            count[size++] = n;
            from += n;
        }
    }
}
