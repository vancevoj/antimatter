package ee.vance.antimatter.mesher;

import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.Direction;

/**
 * VisGraph with a reusable bit array and queue: the same opaque cells, the same answer. Vanilla's resolve marks every
 * cell it floods in a BitSet and collects the section faces each flooded component touches; the result only depends
 * on which faces are connected through non-opaque cells, so any traversal order gives the same set.
 */
final class Vis {
    private static final Direction[] DIRS = Direction.values();
    /** Index x | z << 4 | y << 8, as VisGraph. */
    private final long[] bits = new long[64];
    private final int[] queue = new int[4096];
    private int opaque;
    private static final int[] EDGES = edges();

    void clear() {
        java.util.Arrays.fill(bits, 0L);
        opaque = 0;
    }

    void setOpaque(int x, int y, int z) {
        int i = x | z << 4 | y << 8;
        bits[i >>> 6] |= 1L << i;
        opaque++;
    }

    private boolean get(int i) {
        return (bits[i >>> 6] & 1L << i) != 0;
    }

    private void set(int i) {
        bits[i >>> 6] |= 1L << i;
    }

    VisibilitySet resolve() {
        VisibilitySet v = new VisibilitySet();
        if (opaque < 256) {
            v.setAll(true);
        } else if (opaque == 4096) {
            v.setAll(false);
        } else {
            for (int i : EDGES) {
                if (!get(i)) {
                    int faces = flood(i);
                    for (int a = 0; a < 6; a++) {
                        if ((faces >> a & 1) != 0) {
                            for (int b = 0; b < 6; b++) {
                                if ((faces >> b & 1) != 0) {
                                    v.set(DIRS[a], DIRS[b], true);
                                }
                            }
                        }
                    }
                }
            }
        }
        return v;
    }

    /** Bit per Direction ordinal of the section faces the component from {@code start} touches. */
    private int flood(int start) {
        int head = 0;
        int tail = 0;
        queue[tail++] = start;
        set(start);
        int faces = 0;
        while (head < tail) {
            int i = queue[head++];
            int x = i & 15;
            int z = i >> 4 & 15;
            int y = i >> 8 & 15;
            if (x == 0) {
                faces |= 1 << 4; // WEST
            } else if (x == 15) {
                faces |= 1 << 5; // EAST
            }
            if (y == 0) {
                faces |= 1; // DOWN
            } else if (y == 15) {
                faces |= 1 << 1; // UP
            }
            if (z == 0) {
                faces |= 1 << 2; // NORTH
            } else if (z == 15) {
                faces |= 1 << 3; // SOUTH
            }
            if (y > 0 && !get(i - 256)) {
                set(i - 256);
                queue[tail++] = i - 256;
            }
            if (y < 15 && !get(i + 256)) {
                set(i + 256);
                queue[tail++] = i + 256;
            }
            if (z > 0 && !get(i - 16)) {
                set(i - 16);
                queue[tail++] = i - 16;
            }
            if (z < 15 && !get(i + 16)) {
                set(i + 16);
                queue[tail++] = i + 16;
            }
            if (x > 0 && !get(i - 1)) {
                set(i - 1);
                queue[tail++] = i - 1;
            }
            if (x < 15 && !get(i + 1)) {
                set(i + 1);
                queue[tail++] = i + 1;
            }
        }
        return faces;
    }

    private static int[] edges() {
        int[] out = new int[1352];
        int k = 0;
        for (int l = 0; l < 16; l++) {
            for (int i1 = 0; i1 < 16; i1++) {
                for (int j1 = 0; j1 < 16; j1++) {
                    if (l == 0 || l == 15 || i1 == 0 || i1 == 15 || j1 == 0 || j1 == 15) {
                        out[k++] = l | i1 << 8 | j1 << 4;
                    }
                }
            }
        }
        return out;
    }
}
