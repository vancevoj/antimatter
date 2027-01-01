package ee.vance.antimatter.mesher;

import net.minecraft.client.renderer.chunk.SetVisibility;
import net.minecraft.util.EnumFacing;

import java.util.Arrays;

/** VisGraph: from which side of a section one can see out of which other side. */
final class Flood {
    private static final EnumFacing[] SIDES = EnumFacing.values();
    private final long[] solid = new long[64];
    private final short[] queue = new short[4096];
    private int count;

    void clear() {
        Arrays.fill(solid, 0);
        count = 0;
    }

    void solid(int x, int y, int z) {
        int i = y << 8 | z << 4 | x;
        solid[i >> 6] |= 1L << i;
        count++;
    }

    SetVisibility result() {
        SetVisibility v = new SetVisibility();
        if (count < 256) {
            v.setAllVisible(true);
            return v;
        }
        if (count == 4096) return v;
        long done = 0;
        for (int i = 0; i < 4096; i++) {
            int x = i & 15, z = i >> 4 & 15, y = i >> 8;
            if (x != 0 && x != 15 && y != 0 && y != 15 && z != 0 && z != 15) { i += 14 - x; continue; } // only the outside
            if ((solid[i >> 6] >> i & 1) != 0) continue;
            int sides = fill(i);
            for (int a = 0; a < 6; a++) if ((sides >> a & 1) != 0) for (int b = 0; b < 6; b++) if ((sides >> b & 1) != 0 && (done >> a * 6 + b & 1) == 0) {
                done |= 1L << a * 6 + b;
                v.setVisible(SIDES[a], SIDES[b], true);
            }
        }
        return v;
    }

    private int fill(int from) {
        int head = 0, tail = 0, sides = 0;
        short[] q = queue;
        long[] s = solid;
        q[tail++] = (short) from;
        s[from >> 6] |= 1L << from;
        while (head < tail) {
            int i = q[head++], x = i & 15, z = i >> 4 & 15, y = i >> 8;
            if (y == 0) sides |= 1; else if (free(i - 256)) q[tail++] = (short) (i - 256);
            if (y == 15) sides |= 2; else if (free(i + 256)) q[tail++] = (short) (i + 256);
            if (z == 0) sides |= 4; else if (free(i - 16)) q[tail++] = (short) (i - 16);
            if (z == 15) sides |= 8; else if (free(i + 16)) q[tail++] = (short) (i + 16);
            if (x == 0) sides |= 16; else if (free(i - 1)) q[tail++] = (short) (i - 1);
            if (x == 15) sides |= 32; else if (free(i + 1)) q[tail++] = (short) (i + 1);
        }
        return sides;
    }

    private boolean free(int i) {
        long b = 1L << i;
        if ((solid[i >> 6] & b) != 0) return false;
        solid[i >> 6] |= b;
        return true;
    }
}
