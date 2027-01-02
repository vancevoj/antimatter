package rip.antimatter.land;

import java.nio.ByteBuffer;

/** Each planting stays attached to the block that supports it, including on saved land. */
final class LandPlants {
    static final int GRASS = 0, FERN = 1, POPPY = 2, ORCHID = 3, BLUET = 5, TULIP = 6, DAISY = 10, YELLOW = 11,
            SUNFLOWER = 12, LILAC = 14, TALL = 16, BRACKEN = 18, ROSE = 20, PEONY = 22;
    static final int FIRST = 16;

    private LandPlants() {}

    static int doublePlant(int data) {
        return SUNFLOWER + 2 * Math.min(data & 7, 5);
    }

    static long set(long column, int plant) {
        if (LandColumn.kind(column) != LandColumn.GROUND || !LandColumn.grassy(column)) return column;
        int code;
        switch (plant) {
            case GRASS: code = 1; break;
            case FERN: code = 2; break;
            case TALL: code = 3; break;
            case BRACKEN: code = 7; break;
            default:
                // Floating shelves already use the low colour bits for thickness.
                code = plant == YELLOW ? 6 : 5;
                if (code == 5 && !LandColumn.floating(column)) {
                    int variant = plant >= SUNFLOWER ? 9 + (plant - SUNFLOWER) / 2 : plant - POPPY;
                    column = (column & ~0x030003L) | (variant & 3) | (variant & 12) << 14;
                }
        }
        return column & ~(7L << 59) | (long) code << 59;
    }

    private static int plant(long c, int x, int z) {
        if (LandColumn.kind(c) != LandColumn.GROUND || !LandColumn.grassy(c)) return -1;
        switch (LandColumn.bed(c)) {
            case 1: return GRASS;
            case 2: return FERN;
            case 3: return TALL;
            // Previous files marked a whole meadow, not individual stalks.
            case 4: return (offset(x, z, 0) & 255) < 75 ? GRASS : -1;
            case 5:
                if (LandColumn.floating(c)) return POPPY;
                int variant = (int) c & 3 | (int) (c >>> 14) & 12;
                return variant < 9 ? POPPY + variant : doublePlant(variant - 9);
            case 6: return YELLOW;
            case 7: return BRACKEN;
            default: return -1;
        }
    }

    private static int offset(int x, int z, int y) {
        long n = (long) (x * 3129871) ^ z * 116129781L ^ y;
        return (int) ((n * n * 42317861L + n * 11L) >> 16);
    }

    /** Called twice, first to reserve the exact number of corners, then to fill them.
     * Use the same chunk cuts as the grass below, so plants disappear with their own chunk. */
    static void add(long key, long[] columns, int[] positions, ByteBuffer out, int sky, boolean skyLow) {
        if (LandKey.level(key) != 0 || sky == 0) return;
        int baseX = LandKey.x(key) * 32, baseZ = LandKey.z(key) * 32;
        for (int z = 0; z < 32; z++) for (int x = 0; x < 32; x++) {
            long c = columns[(z + 1) * LandMesher.RIM + x + 1];
            int sprite = plant(c, baseX + x, baseZ + z);
            if (sprite < 0) continue;
            int cell = (z >> 4) * 2 + (x >> 4);
            boolean tall = sprite >= SUNFLOWER;
            if (out == null) {
                positions[cell + 1] += tall ? 16 : 8;
                continue;
            }
            int height = LandColumn.top(c) + 2048;
            int rgb = sprite < POPPY || sprite == TALL || sprite == BRACKEN ? LandWorld.tint(LandColumn.rgb(c)) : 0xffffff;
            int light = LandColumn.light(c);
            // The low byte remains the light map. The spare byte and the four bits
            // above the corner index carry all three in-block offsets.
            int seed = offset(baseX + x, baseZ + z, tall ? 0 : LandColumn.top(c));
            int packed = (skyLow ? light << 4 | sky : sky << 4 | light) | (seed & 0xff0) << 4;
            int at = positions[cell];
            for (int j = 0; j < (tall ? 2 : 1); j++) {
                for (int side = 0; side < 8; side++, at++) {
                    int i = at * LandVertices.BYTES;
                    // In the shadow pass these collapse to a vertical line, never an opaque square.
                    // In the terrain pass the vertex shader opens both crossed cutouts.
                    out.putShort(i, (short) x).putShort(i + 2, (short) (height + j + ((side + 1 >> 1) & 1)));
                    out.putShort(i + 4, (short) z).putShort(i + 6, (short) packed);
                    out.put(i + 8, (byte) (rgb >> 16)).put(i + 9, (byte) (rgb >> 8)).put(i + 10, (byte) rgb);
                    out.put(i + 11, (byte) 255).put(i + 12, (byte) (FIRST + sprite + j));
                    out.put(i + 13, (byte) (side | (seed & 15) << 3)).putShort(i + 14, (short) 0);
                }
            }
            positions[cell] = at;
        }
    }
}
