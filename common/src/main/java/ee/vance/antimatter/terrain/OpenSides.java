package ee.vance.antimatter.terrain;

import java.util.Arrays;

/** Connectivity of air and non-solid blocks in a 16 by 16 by 16 section.
 * The render thread supplies solidity during the first block pass. */
public final class OpenSides {
    private static final int[] STEP = {-256, 256, -16, 16, -1, 1};
    private static final byte[] EDGE = new byte[4096];
    private static final int[] BORDER = new int[4096 - 14 * 14 * 14];
    static {
        int n = 0;
        for (int i = 0; i < 4096; i++) {
            int x = i & 15, y = i >> 8, z = i >> 4 & 15;
            int face = (y == 0 ? 1 : y == 15 ? 2 : 0) | (z == 0 ? 4 : z == 15 ? 8 : 0)
                    | (x == 0 ? 16 : x == 15 ? 32 : 0);
            EDGE[i] = (byte)face;
            if (face != 0) BORDER[n++] = i;
        }
    }

    private final int[] pending = new int[4096];
    private final boolean[] used = new boolean[4096];
    private int count;

    public void clear() {
        Arrays.fill(used, false);
        count = 0;
    }

    public void solid(int x, int y, int z) {
        int p = (y & 15) << 8 | (z & 15) << 4 | x & 15;
        if (!used[p]) {
            used[p] = true;
            count++;
        }
    }

    /** Flood each boundary component once. Treat sparse sections as entirely open. */
    public long links() {
        if (count < 256) return Walk.OPEN;
        if (count == 4096) return 0;
        long result = 0;
        for (int root : BORDER) {
            if (used[root]) continue;
            used[root] = true;
            pending[0] = root;
            int sides = 0, end = 1;
            for (int head = 0; head < end; head++) {
                int i = pending[head], face = EDGE[i];
                sides |= face;
                if (sides == 63) return Walk.OPEN;
                for (int d = 0; d < 6; d++) {
                    int j = i + STEP[d];
                    if ((face & (1 << d)) == 0 && !used[j]) {
                        used[j] = true;
                        pending[end++] = j;
                    }
                }
            }
            for (int d = 0; d < 6; d++) if ((sides & (1 << d)) != 0) result |= (long)sides << (d * 6);
        }
        return result;
    }
}
