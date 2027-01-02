package rip.antimatter.land;

import java.nio.ByteBuffer;

/** Which chunks the game itself draws at the moment, one bit each. There the land is left out, everywhere else it shows. */
public final class LandMask {
    /** Chunks the table is wide. It repeats, so it moves with the eye without being copied. */
    public static final int SIDE = 256, BYTES = SIDE * SIDE / 8, REACH = 126;
    private final int[] bits = new int[SIDE * SIDE / 32];
    private int version;
    /**
     * Chunks further away than this keep their land under them. Shader packs let the edge of the real chunks fade, and what shows
     * through there is the land.
     */
    private int within = Integer.MAX_VALUE, eyeX, eyeZ;

    /** {@code within}: in chunks. */
    public void eye(int x, int z, int within) {
        if (this.within == within && (within == Integer.MAX_VALUE || x == eyeX && z == eyeZ)) return;
        eyeX = x;
        eyeZ = z;
        this.within = within;
        version++;
    }

    /** The land is left out here. */
    public boolean hides(int x, int z) {
        return get(x, z) && near(x, z);
    }

    private boolean near(int x, int z) {
        long dx = x - eyeX, dz = z - eyeZ;
        return within == Integer.MAX_VALUE || dx * dx + dz * dz <= (long) within * within;
    }

    public boolean get(int x, int z) {
        return (bits[word(x, z)] >>> (x & 31) & 1) != 0;
    }

    public void set(int x, int z, boolean on) {
        int w = word(x, z), bit = 1 << (x & 31);
        if ((bits[w] & bit) != 0 == on) return;
        bits[w] ^= bit;
        version++;
    }

    /** Forgets every chunk further than this from the eye: nobody asks for those any more, and the game draws none of them. */
    public void keep(int eyeChunkX, int eyeChunkZ, int reach) {
        for (int i = 0; i < bits.length; i++) {
            if (bits[i] == 0) continue;
            int left = bits[i], z = eyeChunkZ + (byte) ((i >> 3) - eyeChunkZ);
            for (int b = left; b != 0; b &= b - 1) {
                int x = eyeChunkX + (byte) (((i & 7) << 5 | Integer.numberOfTrailingZeros(b)) - eyeChunkX);
                if (Math.abs(x - eyeChunkX) > reach || Math.abs(z - eyeChunkZ) > reach) left &= ~(b & -b);
            }
            if (left != bits[i]) {
                bits[i] = left;
                version++;
            }
        }
    }

    public void clear() {
        java.util.Arrays.fill(bits, 0);
        version++;
    }

    /** Counts the changes. */
    public int version() {
        return version;
    }

    /** Every chunk of this piece is drawn by the game. */
    public boolean covers(long key, int eyeChunkX, int eyeChunkZ) {
        int level = LandKey.level(key);
        if (level > LandView.CUT_LEVEL) return false;
        int side = 2 << level, x0 = LandKey.x(key) * side, z0 = LandKey.z(key) * side;
        if (Math.abs(x0 - eyeChunkX) >= REACH - side || Math.abs(z0 - eyeChunkZ) >= REACH - side) return false;
        for (int z = 0; z < side; z++) for (int x = 0; x < side; x++) if (!hides(x0 + x, z0 + z)) return false;
        return true;
    }

    /** Some chunk in this piece or right beside it is drawn by the game. {@code reach}: how many chunks away that can be at most. */
    public boolean touches(long key, int eyeChunkX, int eyeChunkZ, int reach) {
        int level = LandKey.level(key);
        if (level > LandView.CUT_LEVEL) return false;
        int side = 2 << level, x0 = LandKey.x(key) * side, z0 = LandKey.z(key) * side;
        int fromX = Math.max(x0 - 1, eyeChunkX - reach), toX = Math.min(x0 + side, eyeChunkX + reach), fromZ = Math.max(z0 - 1, eyeChunkZ - reach), toZ = Math.min(z0 + side, eyeChunkZ + reach);
        for (int z = fromZ; z <= toZ; z++) for (int x = fromX; x <= toX; x++) if (hides(x, z)) return true;
        return false;
    }

    public void write(ByteBuffer to) {
        if (within == Integer.MAX_VALUE) {
            for (int i = 0; i < bits.length; i++) to.putInt(i * 4, bits[i]);
            return;
        }
        for (int i = 0; i < bits.length; i++) to.putInt(i * 4, 0);
        for (int z = eyeZ - within; z <= eyeZ + within; z++) {
            for (int x = eyeX - within; x <= eyeX + within; x++) {
                if (hides(x, z)) to.putInt(word(x, z) * 4, to.getInt(word(x, z) * 4) | 1 << (x & 31));
            }
        }
    }

    private static int word(int x, int z) {
        return (z & SIDE - 1) * (SIDE / 32) + ((x & SIDE - 1) >> 5);
    }
}
