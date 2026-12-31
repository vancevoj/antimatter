package ee.vance.antimatter.land;

/** The shape and climate of a world as its seed gives them. Every worker has one of its own, so it may remember things. */
public interface LandGround {
    /** No ground here: the sky between the islands of the End. */
    int NONE = Integer.MIN_VALUE;

    /**
     * @param look  the biome's name for {@link LandLook}
     * @param guess colour of its ground while nobody has seen it
     * @param snow  the ground is white at this height, {@code ice} the water frozen
     */
    record Climate(String look, int guess, int water, boolean snow, boolean ice) {
    }

    /** The first block above the ground. {@code near}: the height of a place close by, or NONE. */
    int height(int x, int z, int near);

    /** The same without overhangs and small bumps, many times as fast. Where the world has no such formula: {@link #height}. */
    default int rough(int x, int z, int near) {
        return height(x, z, near);
    }

    /** Whether a rough formula tells about the same heights as the exact one, seen at some places. */
    static boolean agree(LandGround g, LandSeed.Density rough, int low, int high) {
        long sum = 0;
        int n = 0;
        for (int i = 0; i < 24; i++) {
            int x = (i * 7919 % 4001 - 2000) * 4, z = (i * 104729 % 4001 - 2000) * 4, a = g.height(x, z, NONE), b = LandSeed.surface(rough, x, z, low, high, NONE);
            if (a == NONE && b == NONE) continue;
            if (a == NONE || b == NONE) return false;
            sum += Math.abs(a - b);
            n++;
        }
        return n > 0 && sum <= 16L * n;
    }

    Climate climate(int x, int y, int z);

    /** The first block above still water. */
    int sea();
}
