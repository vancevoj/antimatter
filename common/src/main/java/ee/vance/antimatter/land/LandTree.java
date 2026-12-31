package ee.vance.antimatter.land;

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
        while (first < c.length && !bare(c[first])) first++;
        if (first == c.length) return;
        int n = LandKey.SIZE, reach = level == 0 ? 2 : 1;
        long[] old = c.clone();
        for (int at = first; at < c.length; at++) {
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
            c[at] = LandColumn.shaped(v, ee.vance.antimatter.plain.Old.clamp(gap, 0, Math.max(0, top - ground - 1)), tree, trunk);
        }
    }

    private static boolean bare(long c) {
        return LandColumn.kind(c) == LandColumn.TREE && !LandColumn.shaped(c);
    }
}
