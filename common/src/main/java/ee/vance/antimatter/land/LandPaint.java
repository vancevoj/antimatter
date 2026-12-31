package ee.vance.antimatter.land;

/** Turns a height and a biome into a column. Trees: {@link LandTree}. */
public final class LandPaint {
    private LandPaint() {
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
        return ee.vance.antimatter.plain.Old.clamp(Math.round((part - MIXED * snow) / (1 - MIXED)), 20, 255);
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
    private static final int SEA = 0xB5AB86;

    public static int mix(int a, int b, double share) {
        int s = (int) Math.round(share * 256), o = 256 - s;
        return ((a >> 16 & 255) * o + (b >> 16 & 255) * s >> 8) << 16 | ((a >> 8 & 255) * o + (b >> 8 & 255) * s >> 8) << 8 | (a & 255) * o + (b & 255) * s >> 8;
    }

    static int scale(int c, double by) {
        return (int) ((c >> 16 & 255) * by) << 16 | (int) ((c >> 8 & 255) * by) << 8 | (int) ((c & 255) * by);
    }

    /** 0 to 1, the same for the same place. */
    static double random(int x, int z, int salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ salt * 0x165667B19E3779F9L;
        h = (h ^ h >>> 32) * 0xD6E8FEB86659FD93L;
        h = (h ^ h >>> 32) * 0xD6E8FEB86659FD93L;
        return (h >>> 40) * 0x1p-24;
    }
}
