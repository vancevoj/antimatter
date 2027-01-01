package ee.vance.antimatter.terrain;

import java.util.Arrays;

/** Hands out ranges of a buffer. Free ranges are kept in order, neighbours grow together again. */
public final class Arena {
    public final int size;
    private int[] at = new int[64], length = new int[64];
    private int n;
    private int free;

    public Arena(int size) {
        this.size = size;
        at[0] = 0;
        length[0] = free = size;
        n = 1;
    }

    public int free() { return free; }
    public boolean empty() { return free == size; }

    /** The smallest free range that fits; -1 when there is none. */
    public int take(int count) {
        int best = -1, room = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) if (length[i] >= count && length[i] < room) {
            best = i;
            room = length[i];
            if (room == count) break;
        }
        if (best < 0) return -1;
        int r = at[best];
        free -= count;
        if (room == count) {
            System.arraycopy(at, best + 1, at, best, n - best - 1);
            System.arraycopy(length, best + 1, length, best, n - best - 1);
            n--;
        } else {
            at[best] += count;
            length[best] -= count;
        }
        return r;
    }

    public void give(int first, int count) {
        int lo = 0, hi = n;
        while (lo < hi) {
            int m = lo + hi >>> 1;
            if (at[m] < first) lo = m + 1; else hi = m;
        }
        if (lo > 0 && at[lo - 1] + length[lo - 1] > first || lo < n && first + count > at[lo]) throw new IllegalStateException("range given back twice: " + first + "+" + count);
        free += count;
        boolean before = lo > 0 && at[lo - 1] + length[lo - 1] == first, after = lo < n && first + count == at[lo];
        if (before && after) {
            length[lo - 1] += count + length[lo];
            System.arraycopy(at, lo + 1, at, lo, n - lo - 1);
            System.arraycopy(length, lo + 1, length, lo, n - lo - 1);
            n--;
        } else if (before) {
            length[lo - 1] += count;
        } else if (after) {
            at[lo] = first;
            length[lo] += count;
        } else {
            if (n == at.length) {
                at = Arrays.copyOf(at, n * 2);
                length = Arrays.copyOf(length, n * 2);
            }
            System.arraycopy(at, lo, at, lo + 1, n - lo);
            System.arraycopy(length, lo, length, lo + 1, n - lo);
            at[lo] = first;
            length[lo] = count;
            n++;
        }
    }
}
