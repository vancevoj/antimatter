package rip.antimatter.land;

import rip.antimatter.early.Old;

/**
 * What distant trees are like: eight kinds of them, the shape of one nobody has seen, and a shape for those that are only known as a height and a
 * colour (land that 0.6.1 and older have stored, or that a server sends).
 */
final class LandTree {
    static final int OAK = 0, SPRUCE = 1, BIRCH = 2, JUNGLE = 3, ACACIA = 4, DARK = 5, CHERRY = 6, MANGROVE = 7, KINDS = 8;
    /** The colour of the bark: the means of the game's pictures. */
    static final int[] BARK = {0x705734, 0x3B2611, 0xDEDDD9, 0x564519, 0x686157, 0x3D2F1A, 0x38222D, 0x544329};
    /** The names of the leaves and of the bark, for the pictures of both. */
    static final String[] NAMES = {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "cherry", "mangrove"};
    private static final int GRID = 7;
    /** Up to this level a column belongs to one tree, in wider ones there are several. */
    static final int SINGLE = 2;

    private LandTree() {
    }

    /** Which tree a block of leaves or a biome belongs to, by its name. Mods call theirs much the same. -1: the name does not say. */
    static int named(String name) {
        if (has(name, "acacia", "savanna", "baobab")) return ACACIA;
        if (has(name, "spruce", "taiga", "grove", "fir", "pine", "conifer", "cedar", "larch", "redwood", "snowy", "windswept") && !name.contains("mangrove") && !name.contains("cherry")) return SPRUCE;
        if (has(name, "birch", "aspen")) return BIRCH;
        if (has(name, "jungle", "palm", "rubber", "mahogany")) return JUNGLE;
        if (has(name, "dark_oak", "dark_forest", "pale")) return DARK;
        if (has(name, "cherry", "sakura")) return CHERRY;
        if (has(name, "mangrove")) return MANGROVE;
        return has(name, "oak", "azalea", "forest", "plains", "meadow", "swamp") ? OAK : -1;
    }

    private static boolean has(String name, String... parts) {
        for (String p : parts) if (name.contains(p)) return true;
        return false;
    }

    /** By the colour of the leaves, where nothing else is known: needles are dark and bluish, birch and cherry have colours of their own. */
    static int coloured(int rgb) {
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        if (r > g && b > g) return CHERRY;
        if (r * 100 > g * 95 && r * 100 < g * 130 && b * 100 < g * 35) return ACACIA;
        if (b * 100 < g * 12) return JUNGLE;
        if (g > 0 && b * 100 > g * 54 && r * 100 < g * 80) return SPRUCE;
        return r * 100 > g * 72 && r * 100 < g * 85 && b * 100 > g * 42 ? BIRCH : OAK;
    }

    // ---- trees nobody has seen

    /**
     * The tree over a column of land from the seed, 0 between the trees. They stand on a grid of their own, one for every seven by seven blocks at most, moved about
     * inside their place by a number made from it: so the same tree stands at the same place at every level of detail and for every piece that shows it.
     *
     * @param ground how high the ground is in this column, {@code around}: at any place near by. A crown is as high as its trunk says, whatever the ground below its edge does
     * @param share  how much of the ground lies under leaves
     * @param height how high above the ground the leaves are in the mean
     */
    static long column(int level, int x, int z, int ground, Around around, double share, double height, int tree, int leaves) {
        if (level > SINGLE) {
            int h = layer(level, x, z, share, height);
            return h == 0 || around.at(x + (1 << level - 1), z + (1 << level - 1)) == Integer.MIN_VALUE ? 0 : LandColumn.tree(ground + h, ground, 0, leaves, 0, tree, false);
        }
        int gx = Math.floorDiv(x, GRID), gz = Math.floorDiv(z, GRID), cell = 1 << level, best = ground, low = 0;
        // In wide columns a wood is as dense as it is without that, only trees that stand alone would be missed.
        boolean lone = level <= LandMesher.SHAPES || share < .3;
        double stands = stands(share), radius = radius(share, stands), px = x + cell * .5, pz = z + cell * .5;
        boolean trunk = false;
        for (int j = -1; j <= 1; j++) {
            for (int i = -1; i <= 1; i++) {
                int tx = gx + i, tz = gz + j;
                if (LandPaint.random(tx, tz, 1) >= stands) continue;
                double cx = tx * GRID + LandPaint.random(tx, tz, 2) * GRID, cz = tz * GRID + LandPaint.random(tx, tz, 4) * GRID;
                // The column the trunk stands in belongs to the tree, whatever the middle of the column says. So no tree is lost where columns are wide.
                boolean here = lone && (int) Math.floor(cx) >> level == x >> level && (int) Math.floor(cz) >> level == z >> level;
                double r = radius * (.8 + .4 * LandPaint.random(tx, tz, 6)), whole = height * (.85 + .45 * LandPaint.random(tx, tz, 7)) + 1;
                // Here and there one stands far above the others.
                if (tree == JUNGLE && share > .4 && LandPaint.random(tx, tz, 10) < .07) {
                    whole += 12 + 10 * LandPaint.random(tx, tz, 7);
                    r *= 1.3;
                }
                // A square without its corners, as the game's own crowns, around the middle of a block. A round one looks no better and has twice as many edges.
                double dx = Math.abs(Math.floor(cx) + .5 - px), dz = Math.abs(Math.floor(cz) + .5 - pz), t = Math.max(Math.max(dx, dz), (dx + dz) * .7) / r;
                if (!here && t > 1) continue;
                int foot = around.at((int) Math.floor(cx), (int) Math.floor(cz));
                if (foot == Integer.MIN_VALUE) continue;
                // At the edge of an island a crown reaches over ground far below. So much air nobody can write down, and it would be a green tower.
                if (foot + air(tree, whole) - ground > LandColumn.MOST_GAP) continue;
                int top = foot + Math.max(2, top(tree, whole, here ? 0 : t));
                trunk |= here;
                if (top <= best) continue;
                best = top;
                low = foot + air(tree, whole);
            }
        }
        return best == ground ? 0 : LandColumn.tree(best, ground, Math.min(best - 1, low) - ground, leaves, 0, tree, trunk && level <= LandMesher.SHAPES);
    }

    /** The height of the ground at a place, {@link LandGround#NONE} where no tree can stand: in water and on cliffs. */
    interface Around {
        int at(int x, int z);
    }

    /** Denser forests have wider crowns and more of them: crowns of radius r on a grid of 7 cover pi r^2 / 49 of it. */
    private static double stands(double share) {
        return Math.min(1, share * 1.7);
    }

    private static double radius(double share, double stands) {
        return Math.sqrt(share / stands * GRID * GRID / Math.PI) + .5 * share;
    }

    /** A column holds several trees: a forest is a layer with a rough top. Four columns are equally high, so they can share a rectangle. */
    private static int layer(int level, int x, int z, double share, double height) {
        double r = LandPaint.random(x >> level, z >> level, 3);
        return share > .5 || r < share * 1.4 ? Math.max(1, (int) Math.round(height * (.75 + .5 * LandPaint.random(x >> level + 1, z >> level + 1, 5)))) : 0;
    }

    /** How high the leaves reach. {@code t}: 0 over the trunk, 1 at the edge of the crown. */
    private static int top(int tree, double height, double t) {
        return (int) Math.round((java.util.Objects.equals(tree, SPRUCE) ? (height * (t < .3 ? 1 : t < .65 ? .75 : .5)) : (java.util.Objects.equals(tree, ACACIA) || java.util.Objects.equals(tree, DARK) || java.util.Objects.equals(tree, MANGROVE) ? (height - (t > .7 ? 1 : 0)) : (height - (t > .55 ? 2 : 0)))));
    }

    /** Blocks between the ground and the lowest leaves. A crown is as thick as those of the game: four blocks for a small tree, more for a high one. */
    static int air(int tree, double height) {
        if (tree == SPRUCE) return height > 16 ? (int) (height * .45) : height < 5 ? 1 : 2;
        int thick = tree == ACACIA ? 2 : height > 14 ? 7 : height > 9 ? 5 : 4;
        return Math.max(1, (int) Math.round(height) - thick);
    }

    // ---- trees of which only the height is known

    /**
     * Gives the trees of a piece that have no shape one: how thick their crown is follows from its highest place near by, and the trunk stands below that.
     * Whatever has a shape already stays as it is.
     */
    static void grow(int level, long[] c) {
        int first = 0;
        while (first < LandKey.COLUMNS && !bare(c[first])) first++; // what is below land in the air was never stored without a shape
        if (first == LandKey.COLUMNS) return;
        int n = LandKey.SIZE, reach = level == 0 ? 2 : 1;
        long[] old = c.clone();
        for (int at = first; at < LandKey.COLUMNS; at++) {
            long v = old[at];
            if (!bare(v)) continue;
            int x = at % n, z = at / n, top = LandColumn.top(v), highest = top, tree = coloured(LandColumn.rgb(v));
            if (level > SINGLE) {
                c[at] = LandColumn.shaped(v, 0, tree, false);
                continue;
            }
            boolean trunk = level <= LandMesher.SHAPES;
            for (int dz = -reach; dz <= reach; dz++) {
                for (int dx = -reach; dx <= reach; dx++) {
                    int nx = x + dx, nz = z + dz;
                    if ((dx | dz) == 0 || nx < 0 || nz < 0 || nx >= n || nz >= n || LandColumn.kind(old[nz * n + nx]) != LandColumn.TREE) continue;
                    int t = LandColumn.top(old[nz * n + nx]);
                    highest = Math.max(highest, t);
                    // Of several equally high ones a number made from the place decides.
                    if (t > top || t == top && LandPaint.random(nx, nz, 9) > LandPaint.random(x, z, 9)) trunk = false;
                }
            }
            int ground = LandColumn.ground(v), gap = air(tree, Math.max(2, highest - ground));
            c[at] = LandColumn.shaped(v, Old.clamp(gap, 0, Math.max(0, top - ground - 1)), tree, trunk);
        }
    }

    private static boolean bare(long c) {
        return LandColumn.kind(c) == LandColumn.TREE && !LandColumn.shaped(c);
    }
}
