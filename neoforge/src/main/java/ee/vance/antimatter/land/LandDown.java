package ee.vance.antimatter.land;

/**
 * How far below the eye the game draws its own chunks. By itself it stops as far down as the render distance goes: whoever flies
 * higher looks into nothing right below. With the land around that would be a hole in the middle, so there the game goes on
 * downwards. From higher still nobody can tell real chunks from land, and the land has all of it.
 */
public final class LandDown {
    static final int MOST = 40;

    private LandDown() {
    }

    /** In sections of 16 blocks. */
    public static int sections(int renderDistance) {
        return Land.showing() ? Math.max(MOST, renderDistance) : renderDistance;
    }

    /** The render distance from which on a box of two times that and one, rounded up to a power of two, is as tall as the world. */
    public static int box(int renderDistance, int worldSections) {
        int r = renderDistance;
        while (r < 64 && Integer.highestOneBit(2 * r) * 2 < worldSections) r++;
        return r;
    }

    /** The game's own rule for chunks around the eye: a square with round corners (ChunkTrackingView). */
    static boolean seen(int dx, int dz, int renderDistance) {
        long x = Math.max(0, Math.abs(dx) - 1), z = Math.max(0, Math.abs(dz) - 1);
        return x * x + z * z < (long) renderDistance * renderDistance;
    }
}
