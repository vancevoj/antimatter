package rip.antimatter.land;

import rip.antimatter.early.Old;

/** Turns a height and a biome into a column. Trees: {@link LandTree}. */
public final class LandPaint {
    private LandPaint() {
    }

    /**
     * @param level  the piece's level: columns are 2^level blocks wide
     * @param x      the column's place in blocks
     * @param ground the block above the ground
     * @param sea    the block above the water, or a number below every ground
     */
    static long column(int level, int x, int z, int ground, int sea, int water, boolean ice, boolean snow, LandLook.Biome look, int guess) {
        return column(level, x, z, ground, sea, water, ice, snow, look, guess, look == null ? 0 : LandTree.coloured(look.tree()), (a, b) -> ground);
    }

    /**
     * @param tree   which trees grow here ({@link LandTree})
     * @param around the height of the ground at other places
     */
    static long column(int level, int x, int z, int ground, int sea, int water, boolean ice, boolean snow, LandLook.Biome look, int guess, int tree, LandTree.Around around) {
        if (ground < sea) {
            if (ice) return LandColumn.of(LandColumn.GROUND, sea, ground, ICE, 0, false);
            return LandColumn.water(sea, ground, water, 0, bed(guess));
        }
        if (guess == SEA || guess == MILD) guess = ISLAND;
        int rgb = look != null ? look.ground() : guess;
        boolean grassy = look != null ? look.grassy() > .5 : (guess >> 8 & 255) > (guess >> 16 & 255) && (guess >> 8 & 255) > (guess & 255);
        if (snow) {
            rgb = SNOW;
            // What the snow lies on: earth in the plains, stone and ice on mountains. The sides show it. Counted in real worlds: snowy slopes, peaks,
            // beaches and frozen water have at most 28 percent of their ground on earth, everything else 57 and more (between ice spikes the spikes are the rest).
            grassy = look == null || look.grassy() > .4;
        }
        double trees = look != null ? look.trees() : 0;
        if (trees > .02) {
            long crown = LandTree.column(level, x, z, ground, around, Math.min(.95, trees), Math.max(3, look.height()), tree, look.tree());
            if (crown != 0) return snow ? LandColumn.markCapped(crown) : crown;
        }
        return LandColumn.of(LandColumn.GROUND, ground, ground, rgb, 0, grassy);
    }

    /** The mean of the picture of ice, as a column holds it. */
    static final int ICE = 0x7DADFF;
    /** Ice is transparent to more than a third. Below it lies water, and that is dark. */
    private static final int BELOW = 0x04002D;
    private static final double THROUGH = .38;

    /** Ice as it lies on water, and not the one of spikes and glaciers, which is a little darker and lets nothing through. */
    static boolean frozen(int rgb) {
        return (rgb >> 16 & 255) >= 119 && (rgb >> 16 & 255) <= 129 && (rgb >> 8 & 255) >= 168 && (rgb >> 8 & 255) <= 177 && (rgb & 255) >= 248;
    }

    /** What one sees of it, {@code rgb}: its own colour, in any light. */
    static int onWater(int rgb) {
        return mix(rgb, BELOW, THROUGH);
    }

    static final int SNOW = 0xF4F8F8;
    /** So much snow was in the colour of a crown before 0.6.0. */
    private static final double MIXED = .45;

    /**
     * The leaves in the colour of a crown that has snow mixed into it, -1: there is none. A crown with snow is pale and still greenest: at least
     * 110 of every part come from the snow. Nothing else is: pale oak, the palest leaves without snow, has 98 102 96, cherry has more red than green.
     */
    static int uncovered(int rgb) {
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        return Math.min(r, b) < 108 || g < r || g < b ? -1 : bare(r, SNOW >> 16 & 255) << 16 | bare(g, SNOW >> 8 & 255) << 8 | bare(b, SNOW & 255);
    }

    private static int bare(int part, int snow) {
        return Old.clamp(Math.round((part - MIXED * snow) / (1 - MIXED)), 20, 255);
    }

    /** Ground under snow. */
    static boolean white(int rgb) {
        return (rgb >> 16 & 255) > 200 && (rgb >> 8 & 255) > 200 && (rgb & 255) > 200;
    }

    /** What lies under water: sand, gravel, earth, clay, dark stone, prismarine, something white, plants. The same list is in land.vsh. */
    public static final int[] BEDS = {0xDBCFA3, 0x837F7E, 0x866043, 0xA0A6B3, 0x505052, 0x63A495, 0xEDEFEF, 0x4F6B2F};

    /** The one of these that comes closest to a colour. */
    public static int bed(int rgb) {
        if (rgb == SEA) return 1; // cold and temperate seas stand on gravel
        int best = 0, least = Integer.MAX_VALUE;
        for (int i = 0; i < BEDS.length; i++) {
            int r = (rgb >> 16 & 255) - (BEDS[i] >> 16 & 255), g = (rgb >> 8 & 255) - (BEDS[i] >> 8 & 255), b = (rgb & 255) - (BEDS[i] & 255), d = r * r + g * g + b * b;
            if (d < least) {
                least = d;
                best = i;
            }
        }
        return best;
    }

    /** What lies under cold and temperate seas and rivers, and under lukewarm ones. Where such a biome rises out of the water, the game lets grass grow. */
    private static final int SEA = 0xB5AB86, MILD = 0xD5C99B, ISLAND = 0x587346;

    public static int mix(int a, int b, double share) {
        int s = (int) Math.round(share * 256), o = 256 - s;
        return ((a >> 16 & 255) * o + (b >> 16 & 255) * s >> 8) << 16 | ((a >> 8 & 255) * o + (b >> 8 & 255) * s >> 8) << 8 | (a & 255) * o + (b & 255) * s >> 8;
    }

    static int scale(int c, double by) {
        return (int) ((c >> 16 & 255) * by) << 16 | (int) ((c >> 8 & 255) * by) << 8 | (int) ((c & 255) * by);
    }

    /** The ground of a biome nobody has seen yet, from its name and climate. */
    public static int guess(String biome, float temperature, int grass) {
        if (biome.contains("badlands")) return 0xB8642F;
        if (biome.contains("desert") || biome.contains("beach") && !biome.contains("snowy")) return 0xDBCFA3;
        if (biome.contains("lukewarm_ocean")) return MILD;
        if (biome.contains("warm_ocean")) return 0xD5C99A;
        if (biome.contains("ocean") || biome.contains("river")) return SEA;
        if (biome.contains("stony") || biome.contains("jagged") || biome.contains("windswept_gravelly")) return 0x828282;
        if (biome.contains("mushroom")) return 0x6F6265;
        if (biome.startsWith("minecraft:end") || biome.contains("the_end") || biome.contains("small_end")) return 0xDBDE9E;
        if (biome.contains("ice_spikes") || biome.contains("frozen_peaks") || temperature < 0) return 0xF0F6F8;
        return scale(grass, .62);
    }

    /** 0 to 1, the same for the same place. */
    static double random(int x, int z, int salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ salt * 0x165667B19E3779F9L;
        h = (h ^ h >>> 32) * 0xD6E8FEB86659FD93L;
        h = (h ^ h >>> 32) * 0xD6E8FEB86659FD93L;
        return (h >>> 40) * 0x1p-24;
    }
}
