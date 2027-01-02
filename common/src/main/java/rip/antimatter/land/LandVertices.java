package rip.antimatter.land;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * A piece as corners for a shader pack's programs for distant land (dh_terrain, dh_water), 16 bytes each, laid out as those programs
 * have known them since Distant Horizons: place in blocks from the piece's corner (three times 16 bits), light (8 bits)
 * and its picture (8, {@link LandSkin} and {@link LandSheet}), colour (four bytes), what it is made of, its side, and of a side under grass or snow the colour of what hangs
 * over its edge, of all else the number of a block of that kind. The corners are sorted by chunk, so land where the game draws itself is left out without making the piece anew.
 */
final class LandVertices {
    static final int BYTES = 16;
    /** Sides as the packs count them: down, up, north, south, west, east. Ours: top, north, south, west, east, and the lower side of a crown. */
    private static final int[] SIDES = {1, 2, 3, 4, 5, 0};
    /** What holds water up at its sides. */
    private static final int FLOOR = 0x8C8260;
    /** {@link LandPaint#SNOW} in 5, 6 and 5 bits. */
    private static final int SNOWY = (LandPaint.SNOW >> 19 & 31) << 11 | (LandPaint.SNOW >> 10 & 63) << 5 | LandPaint.SNOW >> 3 & 31;

    /**
     * Corners in the game's native memory; whoever takes them frees them. {@code starts[i]} to {@code starts[i + 1]}: the corners of chunk i.
     * {@code edges[n * s + i]} to the next, with n chunks: what chunk i needs below its edge to the north, south, west and east (s) where a real chunk stands beside it. Null: nothing.
     */
    record Part(ByteBuffer data, int count, int[] starts, int[] edges) {
        void free() {
            if (data != null) MemoryUtil.memFree(data);
        }
    }

    record Both(Part solid, Part water) {
        void free() {
            solid.free();
            water.free();
        }
    }

    private LandVertices() {
    }

    /** Chunks along one side of a piece that is cut chunk by chunk, else 1. */
    static int chunks(int level) {
        return level <= LandView.CUT_LEVEL ? 2 << level : 1;
    }

    /**
     * @param skyLow the light of the sky is in the lower four bits, the light of blocks above: the two versions differ
     * @param blocks the number of a block state for each kind: packs know water and leaves by it
     * @param pictures see {@code LandBridge.Painter}
     */
    static Both make(LandMesher.Mesh m, boolean skyLow, int sky, int[] blocks, boolean pictures) {
        return new Both(part(m, false, skyLow, sky, blocks, pictures), part(m, true, skyLow, sky, blocks, pictures));
    }

    private static Part part(LandMesher.Mesh m, boolean water, boolean skyLow, int sky, int[] blocks, boolean pictures) {
        int level = LandKey.level(m.key()), side = chunks(level), shift = 4 - level;
        int all = m.starts()[LandMesher.BORDERS];
        int[] starts = new int[side * side + 1];
        for (int i = 0; i < all; i++) if (takes(m, i, water)) starts[cell(m, i, side, shift) + 1] += shallow(m, i, water) ? 20 : 4;
        for (int i = 0; i < side * side; i++) starts[i + 1] += starts[i];
        int count = starts[side * side], cells = side * side;
        int[] edges = water || m.count() == all ? null : new int[4 * cells + 1];
        if (edges != null) {
            edges[0] = count;
            for (int s = 0; s < 4; s++) for (int i = m.starts()[LandMesher.BORDERS + s]; i < m.starts()[LandMesher.BORDERS + s + 1]; i++) if (i % LandMesher.PAGE != 0) edges[s * cells + cell(m, i, side, shift) + 1] += 4;
            for (int i = 0; i < 4 * cells; i++) edges[i + 1] += edges[i];
            count = edges[4 * cells];
        }
        if (count == 0) return new Part(null, 0, starts, null);
        ByteBuffer to = MemoryUtil.memAlloc(count * BYTES);
        int[] next = starts.clone();
        for (int i = 0; i < all; i++) {
            if (!takes(m, i, water)) continue;
            int at = next[cell(m, i, side, shift)];
            next[cell(m, i, side, shift)] = at + 4;
            quad(to, at * BYTES, m.slots()[i * 2], m.slots()[i * 2 + 1], m.kinds()[i], level, water, skyLow, sky, blocks, pictures);
            if (!shallow(m, i, water)) continue;
            // The floor beside it may lie deeper: ground hangs down from all four sides of this one.
            next[cell(m, i, side, shift)] = at + 20;
            int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], x = a & 31, z = a >>> 5 & 31, w = a >>> 10 & 31, l = a >>> 15 & 31, rest = a & (15 << 23 | 15 << 27) | LandMesher.BELOW << 20;
            for (int s = 0; s < 4; s++) {
                int place = (s == 3 ? x + w : x) | (s == 1 ? z + l : z) << 5 | (s < 2 ? w : l) << 10 | s << 15;
                quad(to, (at + 4 + 4 * s) * BYTES, place | rest, b & (4095 << 16 | 7 << 29) | LandMesher.DEEP, LandKind.WATER, level, false, skyLow, sky, blocks, pictures);
            }
        }
        if (edges != null) {
            next = edges.clone();
            for (int s = 0; s < 4; s++) for (int i = m.starts()[LandMesher.BORDERS + s]; i < m.starts()[LandMesher.BORDERS + s + 1]; i++) {
                if (i % LandMesher.PAGE == 0) continue;
                int c = s * cells + cell(m, i, side, shift), at = next[c];
                next[c] = at + 4;
                quad(to, at * BYTES, m.slots()[i * 2], m.slots()[i * 2 + 1], m.kinds()[i], level, false, skyLow, sky, blocks, pictures);
            }
        }
        return new Part(to, count, starts, edges);
    }

    /** Water has only its surface; below it lies a floor among the solid things. */
    private static boolean takes(LandMesher.Mesh m, int i, boolean water) {
        if (i % LandMesher.PAGE == 0) return false;
        int side = m.slots()[i * 2] >>> 20 & 7;
        return water ? side == LandMesher.SURFACE : side != LandMesher.BELOW;
    }

    /** A floor that does not lie as deep as one can. */
    private static boolean shallow(LandMesher.Mesh m, int i, boolean water) {
        int a = m.slots()[i * 2];
        return !water && (a >>> 20 & 7) == LandMesher.SURFACE && (a >>> 27 & 15) < LandMesher.DEEP;
    }

    private static int cell(LandMesher.Mesh m, int i, int side, int shift) {
        if (side == 1) return 0;
        int a = m.slots()[i * 2];
        return ((a >>> 5 & 31) >> shift) * side + ((a & 31) >> shift);
    }

    private static void quad(ByteBuffer to, int at, int a, int b, int kind, int level, boolean water, boolean skyLow, int sky, int[] blocks, boolean pictures) {
        int x = a & 31, z = a >>> 5 & 31, w = (a >>> 10 & 31) + 1, l = a >>> 15 & 31, side = a >>> 20 & 7, lamp = a >>> 23 & 15, top = LandMesher.top(b) + 2048, c = b & 0xFFFF;
        boolean down = side == 0 && (b >>> 28 & 1) != 0, trunk = side == LandMesher.TRUNK;
        if (side == LandMesher.SURFACE) side = 0;
        int drop = side == 0 ? 0 : LandMesher.drop(a, b), skin = a >>> 27;
        // Of a trunk: where it stands in its column, in blocks, and how thick it is.
        int inX = 0, inZ = 0, thick = 1 << level;
        if (trunk) {
            inX = w - 1 & 3;
            inZ = w - 1 >> 2 & 3;
            thick = 1 + (w - 1 >> 4);
            w = 1;
            side = (b >>> 28 & 3) + 1;
        }
        boolean bare = kind == LandKind.WATER || side == LandMesher.BELOW;
        // Ground that looks otherwise below its edge: then the second colour goes along.
        boolean layers = pictures && side != 0 && !bare && !trunk && (LandSkin.grown(skin) || skin == LandSkin.SNOW_EARTH);
        int red = (c >> 11 & 31) * 255 / 31, green = (c >> 5 & 63) * 255 / 63, blue = (c & 31) * 255 / 31, alpha = 255;
        if (side == LandMesher.BELOW) {
            // The ground of the real chunk beside it, from the floor of this water on: above it one looks on into the water.
            int floor = kind == LandKind.WATER ? a >>> 27 & 15 : 0, rgb = LandPaint.BEDS[b >>> 29];
            side = (a >>> 15 & 3) + 1;
            top = Math.max(0, top - floor);
            drop = Math.max(0, (b & 255) - floor);
            sky = Math.max(0, sky - (a >>> 27 & 15));
            red = rgb >> 16 & 255;
            green = rgb >> 8 & 255;
            blue = rgb & 255;
            kind = LandKind.SAND;
        } else if (kind == LandKind.WATER) {
            if (water) {
                alpha = 170;
                // The biome's colour times the mean of the game's grey picture of water.
                red = red * 177 / 255;
                green = green * 177 / 255;
                blue = blue * 177 / 255;
            } else {
                // The floor, and what holds the water up at its sides.
                top = Math.max(0, top - (side == 0 ? a >>> 27 & 15 : LandMesher.DEEP));
                int rgb = side == 0 ? LandPaint.BEDS[b >>> 29] : FLOOR;
                if (side == 0) sky = Math.max(0, sky - (a >>> 27 & 15));
                red = rgb >> 16 & 255;
                green = rgb >> 8 & 255;
                blue = rgb & 255;
                kind = LandKind.SAND;
            }
        } else if (!trunk && !down) {
            int rgb = LandSkin.calm(skin, red << 16 | green << 8 | blue, side == 0, side == 0 ? b >>> 29 : b >>> 28 & 3, drop, level);
            red = rgb >> 16;
            green = rgb >> 8 & 255;
            blue = rgb & 255;
        }
        int picture = bare ? LandSkin.PLAIN : trunk ? LandSkin.BARK + skin : skin;
        int light = (skyLow ? lamp << 4 | sky : sky << 4 | lamp) | (pictures ? picture << 8 : 0), rim = skin == LandSkin.SNOW_EARTH ? SNOWY : c;
        // Packed ice has more red, and so it stays apart from ice on water (LandPaint.onWater).
        boolean frozen = !trunk && !down && skin == LandSkin.ICE && kind == LandKind.STONE && (c >> 11 & 31) < 16;
        boolean leaves = !trunk && !down && kind != LandKind.SAND && kind != LandKind.WATER && LandSkin.leaves(skin) && !(side == 0 && LandSkin.capped(skin));
        for (int corner = 0; corner < 4; corner++, at += BYTES) {
            int u = corner >> 1, v = corner == 1 || corner == 2 ? 1 : 0, px = x, pz = z, py = top;
            switch (side) {
                case 0 -> {
                    // Seen from below the corners go round the other way.
                    px += (down ? 1 - u : u) * w;
                    pz += v * (l + 1);
                }
                case 1 -> px += (1 - u) * w;
                case 2 -> {
                    px += u * w;
                    pz++;
                }
                case 3 -> pz += u * w;
                default -> {
                    px++;
                    pz += (1 - u) * w;
                }
            }
            if (side != 0) py = Math.max(0, py - v * drop);
            to.putShort(at, (short) ((x << level) + inX + (px - x) * thick)).putShort(at + 2, (short) py).putShort(at + 4, (short) ((z << level) + inZ + (pz - z) * thick)).putShort(at + 6, (short) light);
            double shade = leaves ? LandSkin.leaf(side == 0, v == 1, drop, x, z, top) : 1;
            to.put(at + 8, (byte) Math.min(255, red * shade)).put(at + 9, (byte) Math.min(255, green * shade)).put(at + 10, (byte) Math.min(255, blue * shade)).put(at + 11, (byte) alpha);
            to.put(at + 12, (byte) kind).put(at + 13, (byte) SIDES[down ? 5 : side]).putShort(at + 14, (short) (layers ? rim : blocks[frozen ? LandKind.ICE : kind]));
        }
    }
}
