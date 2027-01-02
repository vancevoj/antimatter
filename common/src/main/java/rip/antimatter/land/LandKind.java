package rip.antimatter.land;

/** What a column is made of, in the numbers shader packs know (DH_BLOCK_...): they let leaves shine through, water mirror and snow glitter. */
final class LandKind {
    static final int LEAVES = 1, STONE = 2, WOOD = 3, DIRT = 5, SNOW = 8, SAND = 9, TERRACOTTA = 10, LAVA = 11, WATER = 12, GRASS = 13, ILLUMINATED = 15;

    private LandKind() {
    }

    static int of(long v) {
        int kind = LandColumn.kind(v);
        if (kind == LandColumn.WATER) return WATER;
        if (LandColumn.light(v) >= 14) return LandColumn.rgb(v) == 0xf57812 ? LAVA : ILLUMINATED;
        if (kind == LandColumn.TREE) return LEAVES;
        int rgb = LandColumn.rgb(v), r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        if (Math.min(r, Math.min(g, b)) > 215) return SNOW;
        if (LandColumn.grassy(v)) return GRASS;
        if (r > 180 && g > 160 && b > 110 && r - b > 25) return SAND;
        if (r > 140 && r - b > 70) return TERRACOTTA;
        return r - b > 25 ? DIRT : STONE;
    }
}
