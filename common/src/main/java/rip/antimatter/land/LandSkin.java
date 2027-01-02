package rip.antimatter.land;

import rip.antimatter.early.Old;

/**
 * What a rectangle of distant land looks like from close by: which pictures lie on it, and what the other faces of the same ground look like. From far
 * away a step is thinner than a pixel, and whether one meets its white top or its brown side is chance. So with the distance both go
 * towards the mean of the two (land.vsh, for shader packs {@link LandVertices}), and for that each has to know the other. Five bits.
 */
final class LandSkin {
    /** The leaves of the eight trees of {@link LandTree}, and the same with snow on top: the colour is that of the leaves on all sides. */
    static final int LEAVES = 0, CAPPED = 8;
    /** Nothing special. Grass on earth, and a side of it that is mostly earth. */
    static final int PLAIN = 16, GRASS = 17, CUT = 18, EARTH = 19, STONE = 20, SAND = 21;
    /** Snow as a layer on earth and on stone, whole blocks of it, and spikes of ice under it. */
    static final int SNOW_EARTH = 22, SNOW_STONE = 23, SNOW = 24, SNOW_ICE = 25;
    static final int TERRACOTTA = 26, GRAVEL = 27;
    /** A side of grass on earth so steep that a quarter of it is stone. */
    static final int STEEP = 28;
    /** The same where more than half is stone: below the earth under the grass it goes on as stone. */
    static final int ROCKY = 31;
    /** Frozen water, and ice that lies open. */
    static final int ICE = 30;
    /** Not a skin, only a picture: how far grass and snow hang down over the side of their block. */
    static final int FRINGE = 29;
    /** Not in the five bits: a trunk is a side of its own, and its bark stands behind all others in the list of pictures. */
    static final int BARK = 32, COUNT = BARK + LandTree.KINDS;

    private LandSkin() {
    }

    /** For the graphics card: the pictures of all skins, eight numbers each. */
    static final int PICTURES = COUNT * 8;

    /** The name of the picture that belongs to it, null: it has none. */
    static String picture(int skin) {
        if (skin >= BARK) return LandTree.NAMES[skin - BARK] + "_log";
        if (leaves(skin)) return LandTree.NAMES[skin & 7] + "_leaves";
        switch (skin) {
            case GRASS: return "grass_block_top";
            case EARTH: return "dirt";
            case STONE: return "stone";
            case SAND: return "sand";
            case SNOW: return "snow";
            case SNOW_ICE: case ICE: return "packed_ice";
            case TERRACOTTA: return "terracotta";
            case GRAVEL: return "gravel";
            case FRINGE: return "grass_block_side_overlay";
            default: return null;
        }
    }

    /** How bright the colour of a column is against the mean of its picture. */
    static double bright(int skin) {
        return leaves(skin) ? SHADE : 1;
    }

    /** Leaves lie in their own shade: from far away a tree is darker than its texture. */
    static final double SHADE = .82;

    /** Of the top of a column. */
    static int of(long v) {
        if (LandColumn.kind(v) == LandColumn.TREE) return (LandColumn.capped(v) ? CAPPED : LEAVES) + tree(v);
        int rgb = LandColumn.rgb(v);
        if (LandPaint.white(rgb)) return LandColumn.icy(v) ? SNOW_ICE : LandColumn.drift(v) ? SNOW : LandColumn.grassy(v) ? SNOW_EARTH : SNOW_STONE;
        if (LandColumn.grassy(v)) return GRASS;
        if ((rgb & 255) > 225 && (rgb & 255) - (rgb >> 16 & 255) > 60) return ICE;
        switch (LandKind.of(v)) {
            case LandKind.SAND: return SAND;
            case LandKind.TERRACOTTA: return TERRACOTTA;
            case LandKind.DIRT: return EARTH;
            case LandKind.STONE: return stony(rgb) ? STONE : PLAIN;
            default: return PLAIN;
        }
    }

    static int tree(long v) {
        return LandColumn.shaped(v) ? LandColumn.tree(v) : LandTree.coloured(LandColumn.rgb(v));
    }

    /** Grey, and neither black nor white: everything else of that kind may be a roof or a road. */
    private static boolean stony(int rgb) {
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255, most = Math.max(r, Math.max(g, b)), least = Math.min(r, Math.min(g, b));
        return most - least < 14 && most > 70 && most < 170;
    }

    /**
     * How much of a crown under snow is white from above, by level: nearly all of a single block; where a column holds several trees one also looks
     * into the dark between them. The sides are leaves, with a little of the snow that lies on the lower branches. The same numbers are in land.vsh.
     */
    private static final double[] CAPS = {.95, .9, .8, .6};
    private static final double LAYERS = .1;

    /** The colour of a crown under snow. {@code rgb}: that of its leaves. */
    private static int snowed(int rgb, boolean top, int level) {
        return LandPaint.mix(rgb, LandPaint.SNOW, top ? CAPS[Math.min(level, CAPS.length - 1)] : level > 0 ? LAYERS : 0);
    }

    /**
     * How far the colours of a step have come to the one its top and its sides have together, by level: what land.vsh does in every frame from the distance and the height of the eye is
     * made once for a shader pack, whose programs know nothing of it, for the distance at which columns of that width usually lie. Close ones keep clean tops.
     */
    private static final double[] CALM = {.25, .6, .75, .8};
    /** As one looks down from a hill at land some hundred blocks away. */
    private static final double DOWN = .12;

    /**
     * The colour of a top or a side for a shader pack.
     *
     * @param bits of a top how steep it is there (LandMesher.slope), of a side how far it is to the next step up (LandMesher.run)
     * @param drop how far down a side goes
     */
    static int calm(int skin, int rgb, boolean top, int bits, int drop, int level) {
        int own = rgb, other = rgb;
        if (capped(skin)) {
            own = snowed(rgb, top, level);
            other = snowed(rgb, !top, level);
        } else if (top) other = sides(skin, rgb, bits);
        else if (grown(skin)) own = wall(skin, rgb);
        else if (skin >= SNOW_EARTH && skin <= SNOW_ICE) other = LandPaint.SNOW;
        if (own == other) return own;
        // Of the snow on trees a little less than without a pack: packs light what looks up more than what stands, and mixed in it would shine on the sides too.
        double seen = DOWN, run = (leaves(skin) ? 2 : 1 << bits) * (1 << level);
        double share = !top ? seen * run / (seen * run + .75 * drop) : bits == 0 ? 1 : seen / (seen + .07 * (1 << bits));
        int both = LandPaint.mix(top ? other : own, top ? own : other, share);
        return LandPaint.mix(own, both, CALM[Math.min(level, CALM.length - 1)]);
    }

    static final int EARTHY = 0x866043, STONY = 0x7E7E7E;

    /**
     * How bright a corner of leaves is for a shader pack, which has no pictures for them. A side is darker at its lower edge, where less light comes down between the branches, and that
     * more so where a whole tree is one pillar; a top is a little lighter or darker than the next one. In the mean a wood stays as bright as it was.
     */
    static double leaf(boolean top, boolean lower, int drop, int x, int z, int height) {
        if (top) return .92 + .16 * LandPaint.random(x * 31 + height, z, 13);
        return lower ? drop > 6 ? .6 : .82 : 1.12;
    }

    /** Sides of grass on earth: their colour is that of the grass, and what is seen of the earth follows from the skin. */
    static boolean grown(int skin) {
        return skin == GRASS || skin == CUT || skin == STEEP || skin == ROCKY;
    }

    /** The colour of a whole side, {@code rgb}: the one that is written down for it. */
    static int wall(int skin, int rgb) {
        switch (skin) {
            case GRASS: return LandPaint.mix(rgb, EARTHY, .3);
            case CUT: return LandPaint.mix(rgb, EARTHY, .8);
            case STEEP: return LandPaint.mix(LandPaint.mix(rgb, EARTHY, .8), STONY, .25);
            case ROCKY: return LandPaint.mix(LandPaint.mix(rgb, EARTHY, .8), STONY, .62);
            default: return rgb;
        }
    }

    /** What the sides of a top look like, roughly: the mesher knows it better for every single one (LandMesher.flank). The same numbers are in land.vsh. */
    private static int sides(int skin, int rgb, int slope) {
        switch (skin) {
            case GRASS: return LandPaint.mix(rgb, EARTHY, .3);
            case SNOW_EARTH: return LandPaint.mix(rgb, EARTHY, .8);
            case SNOW_STONE: return LandPaint.mix(rgb, STONY, .55);
            case SNOW:
                return LandPaint.mix(LandPaint.scale(rgb, .8), 0x826F61, Old.clamp((slope - 2) * .25, 0, .75));
            case SNOW_ICE: return LandPaint.mix(rgb, 0x8DB4FA, .8);
            default: return rgb;
        }
    }

    static boolean leaves(int skin) {
        return skin < PLAIN;
    }

    static boolean capped(int skin) {
        return skin >= CAPPED && skin < PLAIN;
    }
}
