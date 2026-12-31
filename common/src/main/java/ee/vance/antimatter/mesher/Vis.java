package ee.vance.antimatter.mesher;

import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.Direction;

/**
 * Through which sides of a section one can see each other side. The game floods the open blocks one by one; here a row
 * of 16 is one number and is filled at once. The answer is the same: it only depends on which open blocks hang together.
 */
final class Vis {
    private static final Direction[] DIRS = Direction.values();
    /** Rows of blocks that are not full, by y * 16 + z, bit x. */
    final int[] open = new int[256];
    private final int[] now = new int[256], queue = new int[256];
    private final boolean[] waits = new boolean[256];

    VisibilitySet resolve(int full) {
        VisibilitySet v = new VisibilitySet();
        if (full < 256) {
            v.setAll(true);
            return v;
        }
        if (full == 4096) return v;
        long pairs = 0;
        for (int r = 0; r < 256; r++) {
            int y = r >> 4, z = r & 15, edge = y == 0 || y == 15 || z == 0 || z == 15 ? 0xFFFF : 0x8001;
            for (int s; (s = open[r] & edge) != 0; ) {
                int sides = flood(r, s & -s);
                for (int a = 0; a < 6; a++) if ((sides >> a & 1) != 0) pairs |= (long) sides << a * 6;
            }
        }
        if (pairs == 0xFFFFFFFFFL) {
            v.setAll(true);
            return v;
        }
        for (int a = 0; a < 6; a++) for (int b = a; b < 6; b++) if ((pairs >> a * 6 + b & 1) != 0) v.set(DIRS[a], DIRS[b], true);
        return v;
    }

    /** Takes everything that hangs together with one open block out of the open ones; returns the sides of the section it touches. */
    private int flood(int row, int seed) {
        int sides = 0, head = 0, waiting = 1;
        now[row] = seed;
        queue[0] = row;
        waits[row] = true;
        while (waiting > 0) {
            int r = queue[head];
            head = head + 1 & 255;
            waiting--;
            waits[r] = false;
            int o = open[r], s = now[r] & o;
            now[r] = 0;
            if (s == 0) continue;
            // along the row, both ways
            int p = o;
            s |= p & s << 1 | p & s >>> 1;
            int q = p & p << 1;
            int u = p & p >>> 1;
            s |= q & s << 2 | u & s >>> 2;
            q &= q << 2;
            u &= u >>> 2;
            s |= q & s << 4 | u & s >>> 4;
            q &= q << 4;
            u &= u >>> 4;
            s |= q & s << 8 | u & s >>> 8;
            open[r] = o & ~s;
            int y = r >> 4, z = r & 15;
            if (y == 0) sides |= 1;
            if (y == 15) sides |= 2;
            if (z == 0) sides |= 4;
            if (z == 15) sides |= 8;
            if ((s & 1) != 0) sides |= 16;
            if ((s & 0x8000) != 0) sides |= 32;
            for (int k = 0; k < 4; k++) {
                int n = k == 0 ? y > 0 ? r - 16 : -1 : k == 1 ? y < 15 ? r + 16 : -1 : k == 2 ? z > 0 ? r - 1 : -1 : z < 15 ? r + 1 : -1;
                if (n < 0) continue;
                int next = s & open[n];
                if (next == 0) continue;
                now[n] |= next;
                if (!waits[n]) {
                    waits[n] = true;
                    queue[head + waiting++ & 255] = n;
                }
            }
        }
        return sides;
    }
}
