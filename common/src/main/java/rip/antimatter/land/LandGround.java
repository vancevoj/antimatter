package rip.antimatter.land;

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

    /**
     * How the game shapes its terrain: how dense it is at the corners of cells so many blocks wide and tall, and straight lines between them.
     *
     * @param low the world's lowest block, {@code high}: above the highest
     */
    record Solid(LandSeed.Density density, int wide, int tall, int low, int high) {
    }

    /** With it land is worked out with everything that hangs in the air ({@link LandShape}). Null: this world only tells heights. */
    default Solid solid() {
        return null;
    }

    /** What the game lays on the ground, block by block. */
    interface Cover {
        /** In what {@link #at} tells, above the colour: grass or the like with earth below it; a whole block of snow; no layer of snow stays on it; earth; water that stands on the ground, as in a swamp; ice that goes deep. */
        int GRASSY = 1 << 24, SNOW = 1 << 25, BARE = 1 << 26, EARTH = 1 << 27, WET = 1 << 28, DEEP = 1 << 29;
        int UNKNOWN = -1;

        /** Another piece. {@code top}: the height of the ground at any place in it. */
        void begin(LandTree.Around top);

        /** The climate at one block, with the borders of the biomes as the game draws them. The other two are then asked for the same column. */
        Climate climate(int x, int y, int z);

        /** The ground at a height of y may reach up to here: the pillars of eroded badlands, icebergs. */
        int raise(int x, int z, int y);

        /** @param y the first block above the ground, {@code thick}: so much of it */
        int at(int x, int y, int z, int thick, boolean berg);
    }

    /** Null: nobody can be asked. */
    default Cover cover() {
        return null;
    }

    /** The first block above still water. */
    int sea();
}
