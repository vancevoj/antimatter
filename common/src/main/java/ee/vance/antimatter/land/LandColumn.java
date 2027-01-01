package ee.vance.antimatter.land;

/**
 * One column of distant land in one number: what its top looks like and how high it is. 0 is a column nobody knows yet.
 * <pre>
 * bits  0 to 23  colour of the top, red in the highest byte; of water the biome's own colour, as the game multiplies its picture with it
 * bits 24 to 36  height of the top face in blocks, plus 2048
 * bits 37 to 49  height of the ground below a tree or below water, plus 2048
 * bits 50 to 53  block light on the top
 * bits 54 to 56  kind
 * bit  57        seen in the world, not computed from the seed
 * bit  58        grass on earth: the sides are brown
 * bits 59 to 61  what lies under water, a number of {@link LandPaint#BEDS}. Of ground 1: whole blocks of snow, not a thin layer; 2: ice below.
 *                Of a tree 1: snow on the crown, the colour stays that of the leaves
 * bit  62        painted with a guess, nobody had seen the biome: it is painted again when somebody has
 * bit  63        a tree whose shape is known: its crown hangs in the air. Then some places hold something else, chosen so that 0.6.1 and older
 *                see the same tree without its shape: bits 0 to 2 and 16 to 18, the last of blue and red, say how many blocks of air (or trunk) there are
 *                between the ground and the crown, bit 8, the last of green, that the trunk stands here, bits 58, 60 and 61 which tree it is ({@link LandTree}).
 *                Of ground: it floats. Bits 37 to 49 are the real ground below it, and bits 0 to 2, 16 to 18 and 8 say how many blocks thick it is.
 *                0.6.3 and older see a pillar there, as they always did
 * </pre>
 */
public final class LandColumn {
    public static final int GROUND = 1, WATER = 2, TREE = 3, VOID = 4;
    private static final int LOW = 2048, HEIGHT = (1 << 13) - 1;
    private static final long SEEN = 1L << 57, GRASSY = 1L << 58, GUESSED = 1L << 62, SHAPED = 1L << 63, CAP = 1L << 59, TRUNK = 1L << 8;
    /** What the shape of a tree takes from its colour, and the middle of what is left open. */
    private static final int COLOUR = 0xF8FEF8, MIDDLE = 0x040104;
    private static final long KINDS = 1L << 58 | 3L << 60, SHAPE = SHAPED | KINDS | TRUNK | 7 | 7 << 16;
    /** A crown begins at most so many blocks above the ground. */
    static final int MOST_GAP = 63;
    /** What floats is at most so thick, else it is ground down to the bottom. */
    static final int MOST_THICK = 127;

    private LandColumn() {
    }

    public static long of(int kind, int top, int ground, int rgb, int light, boolean grassy) {
        return rgb & 0xFFFFFFL | (long) height(top) << 24 | (long) height(ground) << 37 | (long) (light & 15) << 50 | (long) kind << 54 | (grassy ? GRASSY : 0);
    }

    /** Water of a biome's colour down to a ground of one of the {@link LandPaint#BEDS}. */
    public static long water(int top, int ground, int tint, int light, int bed) {
        return of(WATER, top, ground, tint, light, false) | (long) (bed & 7) << 59;
    }

    /** A tree with a shape. {@code gap}: blocks between the ground and the crown, {@code tree}: a number of {@link LandTree}, {@code trunk}: it stands in this column. */
    static long tree(int top, int ground, int gap, int rgb, int light, int tree, boolean trunk) {
        return shaped(of(TREE, top, ground, rgb, light, false), gap, tree, trunk);
    }

    static long shaped(long c, int gap, int tree, boolean trunk) {
        gap = ee.vance.antimatter.plain.Old.clamp(gap, 0, MOST_GAP);
        return c & ~SHAPE | SHAPED | gap & 7 | (long) (gap >> 3) << 16 | (trunk ? TRUNK : 0) | (long) (tree & 1) << 58 | (long) (tree >> 1 & 3) << 60;
    }

    /** False: a tree older versions or a server have told about, a height and a colour. {@link LandTree#grow} finds a shape for it. */
    static boolean shaped(long c) {
        return c < 0 && kind(c) == TREE;
    }

    /** Ground that hangs in the air. {@code below}: the height of the real ground under it, {@code thick}: how many blocks it goes down from its top. */
    static long floating(long c, int below, int thick) {
        thick = ee.vance.antimatter.plain.Old.clamp(thick, 1, MOST_THICK);
        return c & ~((long) HEIGHT << 37 | SHAPED | TRUNK | 7 | 7 << 16) | SHAPED | (long) height(below) << 37 | thick & 7 | (long) (thick >> 3 & 7) << 16 | (thick >> 6 != 0 ? TRUNK : 0);
    }

    /** An island in the sky, a bridge, a ship: there is air below it, and {@link #ground} is what lies under that. */
    static boolean floating(long c) {
        return c < 0 && kind(c) == GROUND;
    }

    /** How many blocks what floats goes down from its top. */
    static int thick(long c) {
        return (int) c & 7 | (int) (c >>> 16 & 7) << 3 | ((c & TRUNK) != 0 ? 64 : 0);
    }

    /** How little light of the sky comes to the ground below something that hangs in the air: 0 nearly all of it, 3 none. In two bits of its colour nobody sees. */
    static int dim(long c) {
        return (int) (c >> 8) & 3;
    }

    static long dim(long c, int dim) {
        return kind(c) == TREE || floating(c) ? c : c & ~(3L << 8) | (long) dim << 8;
    }

    /** From the game's light of the sky, 0 to 15. */
    static int dimmed(int sky) {
        return sky > 13 ? 0 : sky > 10 ? 1 : sky > 6 ? 2 : 3;
    }

    /** The height of the lower side of what floats. */
    static int under(long c) {
        return top(c) - thick(c);
    }

    /** What floats, as ground that stands. */
    static long grounded(long c) {
        int top = height(top(c));
        return c & ~((long) HEIGHT << 37 | SHAPED | TRUNK | 7 | 7 << 16) | (long) rgb(c) & 0xFFFFFF | (long) top << 37;
    }

    /** Ground at another height. */
    static long at(long c, int top) {
        return c & ~((long) HEIGHT << 24 | (long) HEIGHT << 37) | (long) height(top) << 24 | (long) height(top) << 37;
    }

    /** A tree or water over ground at another height. */
    static long at(long c, int top, int ground) {
        return c & ~((long) HEIGHT << 24 | (long) HEIGHT << 37) | (long) height(Math.max(top, ground + 1)) << 24 | (long) height(ground) << 37;
    }

    /** What floats, with the leaves of the tree on it: from far away nobody sees more of it. */
    static long leafy(long c, long tree) {
        return floating(of(GROUND, top(tree), 0, capped(tree) ? LandPaint.SNOW : rgb(tree), light(c), grassy(c)) | c & SEEN, ground(c), top(tree) - under(c));
    }

    /** How much air is between the heights of two things that float, below 0 where they have blocks at the same height. */
    static int apart(long a, long b) {
        return Math.max(top(a) - thick(a) - top(b), top(b) - thick(b) - top(a));
    }

    /** Blocks of air between the ground and the crown. */
    static int gap(long c) {
        return shaped(c) ? (int) c & 7 | (int) (c >>> 16 & 7) << 3 : 0;
    }

    static boolean trunk(long c) {
        return shaped(c) && (c & TRUNK) != 0;
    }

    /** Which tree it is, a number of {@link LandTree}. */
    static int tree(long c) {
        return (int) (c >>> 58 & 1 | c >>> 59 & 6);
    }

    /** What lies under the water. */
    public static int bed(long c) {
        return (int) (c >>> 59) & 7;
    }

    /** Whole blocks of snow lie here: a small step shows nothing else. */
    static long markDrift(long c) {
        return c | 1L << 59;
    }

    static boolean drift(long c) {
        return kind(c) == GROUND && (bed(c) & 1) != 0;
    }

    /** Snow on ice that goes deep: spikes are blue under their white tops. */
    static long markIcy(long c) {
        return c | 2L << 59;
    }

    static boolean icy(long c) {
        return kind(c) == GROUND && (bed(c) & 2) != 0;
    }

    /** Snow lies on the crown: white from above, the leaves are seen at the sides. */
    static long markCapped(long c) {
        return c | CAP;
    }

    static boolean capped(long c) {
        return kind(c) == TREE && (c & CAP) != 0;
    }

    /** Before 0.6.0 the snow was mixed into the colour of the leaves, and servers may still send it like that. Here the two are taken apart again. */
    static long uncover(long c) {
        if (kind(c) != TREE || shaped(c) || bed(c) != 0) return c;
        int leaves = LandPaint.uncovered(rgb(c));
        return leaves < 0 ? c : markCapped(c & ~0xFFFFFFL | leaves);
    }

    /** The same column, lower. */
    static long lowered(long c, int top) {
        if (floating(c)) return c;
        int ground = Math.min(ground(c), kind(c) == TREE ? top - 3 : top);
        return c & ~((long) HEIGHT << 24 | (long) HEIGHT << 37) | (long) height(top) << 24 | (long) height(ground) << 37;
    }

    /** Known, and there is nothing: between the islands of the End. */
    public static long nothing() {
        return (long) VOID << 54;
    }

    private static int height(int y) {
        return ee.vance.antimatter.plain.Old.clamp(y + LOW, 0, HEIGHT);
    }

    public static boolean known(long c) {
        return c != 0;
    }

    /** Has a top that can be drawn. */
    public static boolean solid(long c) {
        int kind = kind(c);
        return kind != 0 && kind != VOID;
    }

    public static int kind(long c) {
        return (int) (c >>> 54) & 7;
    }

    public static int rgb(long c) {
        return shaped(c) || floating(c) ? (int) c & COLOUR | MIDDLE : (int) c & 0xFFFFFF;
    }

    public static int top(long c) {
        return ((int) (c >>> 24) & HEIGHT) - LOW;
    }

    public static int ground(long c) {
        return ((int) (c >>> 37) & HEIGHT) - LOW;
    }

    /** The height of what it stands on: the ground below a tree, the surface of water. */
    static int base(long c) {
        return kind(c) == TREE ? ground(c) : top(c);
    }

    public static int light(long c) {
        return (int) (c >>> 50) & 15;
    }

    public static boolean seen(long c) {
        return (c & SEEN) != 0;
    }

    public static boolean grassy(long c) {
        return (c & GRASSY) != 0 && !shaped(c);
    }

    static long markGrassy(long c) {
        return c | GRASSY;
    }

    public static long markSeen(long c) {
        return c | SEEN;
    }

    public static boolean guessed(long c) {
        return (c & GUESSED) != 0;
    }

    static long markGuessed(long c) {
        return c | GUESSED;
    }

    static long sure(long c) {
        return c & ~GUESSED;
    }

    /** What a column looks like, whatever its height. */
    static long paint(long c) {
        return look(c) & ~((long) HEIGHT << 24 | (long) HEIGHT << 37);
    }

    /** What a mesh is made from: whether a column was seen, computed or guessed makes no difference to the picture. */
    static long look(long c) {
        return c & ~(SEEN | GUESSED);
    }

    /** Up to this level trunks are drawn, and a merged column with one in it is a tree, however much ground there is beside it. */
    private static final int TRUNKS = LandMesher.SHAPES;

    /** Up to this level half of a column is enough for what floats: thin bridges are still there, two and four blocks wide. */
    private static final int FLOATS = 2;

    /** Two columns of one thing that floats: no more air between their heights than one would call a step at this level. */
    private static boolean together(long a, long b, int level) {
        return apart(a, b) < ee.vance.antimatter.plain.Old.clamp(1 << level, 4, 16);
    }

    /** The one of four that floats and has the most of the others at its height, of several the highest; 0: none floats. */
    private static long floats(long a, long b, long c, long d, int level) {
        if ((a | b | c | d) >= 0) return 0;
        long best = 0;
        int most = 0;
        for (int i = 0; i < 4; i++) {
            long v = i == 0 ? a : i == 1 ? b : i == 2 ? c : d;
            if (!floating(v)) continue;
            int n = 0;
            for (int k = 0; k < 4; k++) {
                long o = k == 0 ? a : k == 1 ? b : k == 2 ? c : d;
                if (floating(o) && together(v, o, level)) n++;
            }
            if (n < most || n == most && top(v) <= top(best)) continue;
            most = n;
            best = v;
        }
        return best;
    }

    static long merge(long a, long b, long c, long d) {
        return merge(a, b, c, d, 1);
    }

    /**
     * Whether a wide column is wood. If it took most of the four, every light wood would be a meadow from afar, and with half of them every wood would grow. So it is one as often as its
     * share of trees says, by a number made of the four: a wood keeps its density at every distance.
     */
    private static boolean wood(long a, long b, long c, long d, int trees, int all) {
        if (trees == 0 || trees == all) return trees > 0;
        long h = (a ^ Long.rotateLeft(b, 17) ^ Long.rotateLeft(c, 31) ^ Long.rotateLeft(d, 47)) * 0x9E3779B97F4A7C15L;
        h = (h ^ h >>> 32) * 0xD6E8FEB86659FD93L;
        return (h >>> 40) * 0x1p-24 * all < trees;
    }

    /** What is so many columns high and one wide is an edge, not a slope. */
    private static final int EDGE = 3;

    /**
     * Where an edge goes through the four. A mean height would put a step into the middle of every cliff, at a height where nothing is. So the column is as high as most of
     * the four are, and of two and two as the higher ones. 0: no edge. Above 0: only what is at least as high counts, below 0: only what is lower. Counted from the lowest height there is.
     */
    private static int cliff(long a, long b, long c, long d, int level) {
        int low = Integer.MAX_VALUE, high = 0, known = 0;
        for (int i = 0; i < 4; i++) {
            long v = i == 0 ? a : i == 1 ? b : i == 2 ? c : d;
            if (!solid(v) || floating(v)) continue;
            int y = base(v) + LOW;
            low = Math.min(low, y);
            high = Math.max(high, y);
            known++;
        }
        if (known < 2 || high - low <= EDGE << level) return 0;
        int middle = low + high + 1 >> 1, upper = 0;
        for (int i = 0; i < 4; i++) {
            long v = i == 0 ? a : i == 1 ? b : i == 2 ? c : d;
            if (solid(v) && !floating(v) && base(v) + LOW >= middle) upper++;
        }
        return upper * 2 >= known ? middle : -middle;
    }

    private static boolean beyond(long v, int cliff) {
        return cliff > 0 ? base(v) + LOW < cliff : base(v) + LOW >= -cliff;
    }

    /**
     * Four columns as one of twice the size. The height is the mean of those that are there, rounded up, so hills keep
     * their outline; ground counts below a tree too, so no wood lifts its clearings. The kind is the one most of them have, the colour the mean of that kind.
     * Where half of it is trees it is one, as a single tree covers little more than one column of level 2 and would often be lost on the way there.
     * What floats stays in the air if it is most of the four, close by also half of them. Else it is gone and only the ground counts: a bridge must not grow with every level.
     * Only what floats at about one height is one thing, or an island and a ledge far below it would become something in the middle between them.
     *
     * @param level the level the column is for
     */
    public static long merge(long a, long b, long c, long d, int level) {
        if (a == b && b == c && c == d) return level <= TRUNKS || !trunk(a) ? a : a & ~TRUNK;
        int known = 0, seen = 0, solid = 0, floor = 0, ground = 0, light = 0, grassy = 0, trunks = 0, floats = 0, grounds = 0;
        long afloat = floats(a, b, c, d, level);
        int cliff = cliff(a, b, c, d, level);
        int[] votes = new int[5];
        for (int i = 0; i < 4; i++) {
            long v = i == 0 ? a : i == 1 ? b : i == 2 ? c : d;
            if (v == 0) continue;
            known++;
            if (seen(v)) seen++;
            if (!solid(v)) continue;
            solid++;
            if (floating(v)) {
                if (together(v, afloat, level)) floats++;
                continue;
            }
            if (cliff != 0 && beyond(v, cliff)) continue;
            votes[kind(v)]++;
            grounds++;
            floor += kind(v) == TREE ? ground(v) : top(v);
            ground += ground(v);
            light = Math.max(light, light(v));
            if (trunk(v)) trunks++;
        }
        if (known == 0) return 0;
        if (solid * 2 < known) return seen * 2 >= known ? markSeen(nothing()) : nothing();
        int kind = GROUND;
        boolean floating = floats > 0 && (floats * 2 > solid || floats * 2 == solid && level <= FLOATS || grounds == 0);
        if (!floating) for (int k = WATER; k <= TREE; k++) if (votes[k] > votes[kind]) kind = k;
        if (floating) trunks = 0;
        else if (level > LandTree.SINGLE && kind != WATER) kind = wood(a, b, c, d, votes[TREE], grounds) ? TREE : GROUND;
        else if (trunks > 0 && level <= TRUNKS || votes[TREE] * 2 >= grounds && level <= LandTree.SINGLE) kind = TREE;
        double r = 0, g = 0, bl = 0;
        int n = 0, bed = 0, capped = 0, top = 0, bottom = 0, shaped = 0, tree = 0;
        for (int i = 0; i < 4; i++) {
            long v = i == 0 ? a : i == 1 ? b : i == 2 ? c : d;
            if (kind(v) != kind || floating(v) != floating || floating && !together(v, afloat, level) || !floating && cliff != 0 && beyond(v, cliff)) continue;
            if (capped(v)) capped++;
            int rgb = rgb(v);
            r += square(rgb >> 16);
            g += square(rgb >> 8);
            bl += square(rgb);
            if (grassy(v)) grassy++;
            n++;
            if (kind != TREE) {
                bed = bed(v);
                if (floating) {
                    top += top(v);
                    bottom += top(v) - thick(v);
                    light = Math.max(light, light(v));
                    if (grounds == 0) floor += ground(v);
                }
                continue;
            }
            top += top(v);
            bottom += ground(v) + gap(v);
            if (!shaped(v)) continue;
            if (shaped++ == 0 || trunk(v)) tree = tree(v);
        }
        int rgb = root(r / n) << 16 | root(g / n) << 8 | root(bl / n);
        long out;
        if (kind == TREE) {
            int below = Math.floorDiv(floor, grounds);
            out = of(TREE, ee.vance.antimatter.plain.Old.ceilDiv(top, n), below, rgb, light, false);
            if (shaped > 0) out = shaped(out, Math.floorDiv(bottom, n) - below, tree, trunks > 0 && level <= TRUNKS);
            if (capped * 2 >= n && capped > 0) out = markCapped(out);
        } else if (floating) {
            top = ee.vance.antimatter.plain.Old.ceilDiv(top, n);
            // With a tree on it (LandReader) it is green, but no earth lies below its leaves.
            out = floating(of(GROUND, top, 0, rgb, light, grassy == n) | (long) bed << 59, Math.floorDiv(floor, grounds == 0 ? n : grounds), top - Math.floorDiv(bottom, n));
        } else {
            out = of(kind, ee.vance.antimatter.plain.Old.ceilDiv(floor, grounds), Math.floorDiv(ground, grounds), rgb, light, grassy * 2 >= n && grassy > 0) | (long) bed << 59;
        }
        return seen * 2 >= known ? markSeen(out) : out;
    }

    private static int square(int v) {
        v &= 255;
        return v * v;
    }

    private static int root(double v) {
        return (int) Math.round(Math.sqrt(v));
    }
}
