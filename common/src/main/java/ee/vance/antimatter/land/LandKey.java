package ee.vance.antimatter.land;

/**
 * The name of a piece of distant land: 32 by 32 columns, each 2^level blocks wide. The place counts in pieces of that
 * level, so the piece that holds four finer ones has half their numbers.
 */
public final class LandKey {
    public static final int SIZE = 32, COLUMNS = SIZE * SIZE, TOP_LEVEL = 10;
    private static final int PLACE = 26;

    private LandKey() {
    }

    public static long of(int level, int x, int z) {
        return (long) level << 2 * PLACE | (x & (1L << PLACE) - 1) << PLACE | z & (1L << PLACE) - 1;
    }

    public static int level(long key) {
        return (int) (key >>> 2 * PLACE);
    }

    public static int x(long key) {
        return (int) (key << 64 - 2 * PLACE >> 64 - PLACE);
    }

    public static int z(long key) {
        return (int) (key << 64 - PLACE >> 64 - PLACE);
    }

    public static long parent(long key) {
        return of(level(key) + 1, x(key) >> 1, z(key) >> 1);
    }

    public static long child(long key, int i) {
        return of(level(key) - 1, x(key) * 2 + (i & 1), z(key) * 2 + (i >> 1));
    }

    /** From the middle of the piece, in blocks. */
    static double distance(long key, double x, double z) {
        double w = width(level(key));
        return Math.hypot((x(key) + .5) * w - x, (z(key) + .5) * w - z);
    }

    /** Width of the piece in blocks. */
    public static int width(int level) {
        return SIZE << level;
    }
}
