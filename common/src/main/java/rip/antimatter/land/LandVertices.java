package rip.antimatter.land;

import java.nio.ByteOrder;

import java.nio.ByteBuffer;

/**
 * Corners sorted by chunk. Keep the compact position, colour, light and side together until upload.
 * The render thread skips pieces covered by real terrain and adds skirts at the seam.
 */
final class LandVertices {
    static final int BYTES = 16;
    /** Sides as the packs count them: down, up, north, south, west, east. Ours: top, north, south, west, east, and the lower side of a crown. */
    private static final int[] SIDES = {1, 2, 3, 4, 5, 0};
    /** What holds water up at its sides. */
    private static final int FLOOR = 0x8C8260;
    private static final int EARTH = 4, STONY = 0x7D7D7D;

    /**
     * Corners ready to upload. {@code starts[i]} to {@code starts[i + 1]}: the corners of chunk i.
     * {@code edges[n * s + i]} to the next, with n chunks: what chunk i needs below its edge to the north, south, west and east (s) where a real chunk stands beside it. Null: nothing.
     */
    static final class Part {
        private final ByteBuffer data;
        final int bottom, top;
        private final int count;
        private final int[] starts;
        private final int[] edges;

        public Part(ByteBuffer data, int count, int[] starts, int[] edges) {
            this.data = data;
            int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
            for (int i = 2; i < count * BYTES; i += BYTES) {
                int height = data.getShort(i) - 2048;
                if (height < low) low = height;
                if (height > high) high = height;
            }
            bottom = low;
            top = high;
            this.count = count;
            this.starts = starts;
            this.edges = edges;
        }

        public ByteBuffer data() { return data; }
        public int count() { return count; }
        public int[] starts() { return starts; }
        public int[] edges() { return edges; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Part)) return false;
            Part that = (Part) value;
            return java.util.Objects.equals(this.data, that.data)
                    && this.count == that.count
                    && java.util.Objects.equals(this.starts, that.starts)
                    && java.util.Objects.equals(this.edges, that.edges);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.data, this.count, this.starts, this.edges);
        }

        void free() {
            // Data is on the Java heap. The client copies it to a shared upload buffer.
        }
    }

    static final class Both {
        private final Part solid;
        private final Part water;

        public Both(Part solid, Part water) {
            this.solid = solid;
            this.water = water;
        }

        public Part solid() { return solid; }
        public Part water() { return water; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Both)) return false;
            Both that = (Both) value;
            return java.util.Objects.equals(this.solid, that.solid)
                    && java.util.Objects.equals(this.water, that.water);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.solid, this.water);
        }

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
     */
    static Both make(LandMesher.Mesh m, long[] columns, boolean skyLow, int sky, int[] blocks) {
        return new Both(part(m, columns, false, skyLow, sky, blocks), part(m, columns, true, skyLow, sky, blocks));
    }

    private static Part part(LandMesher.Mesh m, long[] columns, boolean water, boolean skyLow, int sky, int[] blocks) {
        int level = LandKey.level(m.key()), side = chunks(level), shift = 4 - level;
        int all = m.starts()[LandMesher.BORDERS];
        int[] starts = new int[side * side + 1];
        for (int i = 0; i < all; i++) if (takes(m, i, water)) starts[cell(m, i, side, shift) + 1] += shallow(m, i, water) ? 20 : 4;
        if (!water) LandPlants.add(m.key(), columns, starts, null, sky, skyLow);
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
        ByteBuffer to = ByteBuffer.allocate(count * BYTES).order(ByteOrder.nativeOrder());
        int[] next = starts.clone();
        for (int i = 0; i < all; i++) {
            if (!takes(m, i, water)) continue;
            int at = next[cell(m, i, side, shift)];
            next[cell(m, i, side, shift)] = at + 4;
            quad(to, at * BYTES, m.slots()[i * 2], m.slots()[i * 2 + 1], m.kinds()[i], level, water, skyLow, sky, blocks);
            if (!shallow(m, i, water)) continue;
            // The floor beside it may lie deeper: ground hangs down from all four sides of this one.
            next[cell(m, i, side, shift)] = at + 20;
            int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], x = a & 31, z = a >>> 5 & 31, w = a >>> 10 & 31, l = a >>> 15 & 31, rest = a & (15 << 23 | 15 << 27) | LandMesher.BELOW << 20;
            for (int s = 0; s < 4; s++) {
                int place = (s == 3 ? x + w : x) | (s == 1 ? z + l : z) << 5 | (s < 2 ? w : l) << 10 | s << 15;
                quad(to, (at + 4 + 4 * s) * BYTES, place | rest, b & (4095 << 16 | 7 << 29) | LandMesher.DEEP_FLOOR, LandKind.WATER, level, false, skyLow, sky, blocks);
            }
        }
        if (!water) LandPlants.add(m.key(), columns, next, to, sky, skyLow);
        if (edges != null) {
            next = edges.clone();
            for (int s = 0; s < 4; s++) for (int i = m.starts()[LandMesher.BORDERS + s]; i < m.starts()[LandMesher.BORDERS + s + 1]; i++) {
                if (i % LandMesher.PAGE == 0) continue;
                int c = s * cells + cell(m, i, side, shift), at = next[c];
                next[c] = at + 4;
                quad(to, at * BYTES, m.slots()[i * 2], m.slots()[i * 2 + 1], m.kinds()[i], level, false, skyLow, sky, blocks);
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

    private static void quad(ByteBuffer to, int at, int a, int b, int kind, int level, boolean water, boolean skyLow, int sky, int[] blocks) {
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
        int red = (c >> 11 & 31) * 255 / 31, green = (c >> 5 & 63) * 255 / 63, blue = (c & 31) * 255 / 31, alpha = 255;
        int waterDepth = LandMesher.waterDepth(a);
        if (side == LandMesher.BELOW) {
            // The ground of the real chunk beside it, from the floor of this water on: above it one looks on into the water.
            // How deep the water is around there and what lies under it (LandMesher.calm), so that the edge has no bars.
            int floor = kind == LandKind.WATER ? waterDepth : 0, more = b >>> 14 & 3 | (b >>> 28 & 1) << 2;
            int rgb = LandPaint.mix(LandPaint.BEDS[b >>> 29], LandPaint.BEDS[a >>> 17 & 7], more / 14.);
            side = (a >>> 15 & 3) + 1;
            top = Math.max(0, top - floor);
            drop = Math.max(0, (b & 255) - floor);
            int deep = b >>> 8 & 63; // the sides of a floor have only their own
            sky = Math.max(0, deep == 0 ? sky - waterDepth : Math.round(sky - deep / 4F));
            red = rgb >> 16 & 255;
            green = rgb >> 8 & 255;
            blue = rgb & 255;
            kind = LandKind.SAND;
        } else if (kind == LandKind.WATER) {
            if (water) {
                // Older saved columns used this blue as the default biome tint.
                if (c == LandMesher.pack565(0x3269c4)) red = green = blue = 255;
                int still = LandWorld.still;
                alpha = still >>> 24;
                red = red * (still >> 16 & 255) / 255;
                green = green * (still >> 8 & 255) / 255;
                blue = blue * (still & 255) / 255;
            } else {
                // The floor, and what holds the water up at its sides.
                top = Math.max(0, top - (side == 0 ? waterDepth : LandMesher.DEEP_FLOOR));
                int rgb = side == 0 ? LandPaint.BEDS[b >>> 29] : FLOOR;
                if (side == 0) sky = Math.max(0, sky - waterDepth);
                red = rgb >> 16 & 255;
                green = rgb >> 8 & 255;
                blue = rgb & 255;
                kind = LandKind.SAND;
            }
        } else if (!trunk && !down) {
            int rgb = LandSkin.calm(skin, red << 16 | green << 8 | blue, side == 0, side == 0 ? b >>> 29 : b >>> 28 & 3, drop, level);
            // Below the first blocks of earth a high wall is stone.
            if (side != 0 && drop > EARTH && (LandSkin.grown(skin) || skin == LandSkin.SNOW_EARTH)) rgb = LandPaint.mix(rgb, STONY, (drop - EARTH) / (double) drop);
            red = rgb >> 16;
            green = rgb >> 8 & 255;
            blue = rgb & 255;
        }
        // A water top has no varying face direction. Carry the same depth
        // used for its floor in the unused upper bits of that byte.
        int face = SIDES[down ? 5 : side];
        if (water) face |= Math.min(waterDepth, 15) << 3;
        int light = skyLow ? lamp << 4 | sky : sky << 4 | lamp;
        boolean leaves = !trunk && !down && kind != LandKind.SAND && kind != LandKind.WATER && LandSkin.leaves(skin) && !(side == 0 && LandSkin.capped(skin));
        for (int corner = 0; corner < 4; corner++, at += BYTES) {
            int u = corner >> 1, v = corner == 1 || corner == 2 ? 1 : 0, px = x, pz = z, py = top;
            switch (side) {
                case 0: {
                    // Seen from below the corners go round the other way.
                    px += (down ? 1 - u : u) * w;
                    pz += v * (l + 1);
                    break;
                }
                case 1: px += (1 - u) * w; break;
                case 2: {
                    px += u * w;
                    pz++;
                    break;
                }
                case 3: pz += u * w; break;
                default: {
                    px++;
                    pz += (1 - u) * w;
                    break;
                }
            }
            if (side != 0) py = Math.max(0, py - v * drop);
            to.putShort(at, (short) ((x << level) + inX + (px - x) * thick)).putShort(at + 2, (short) py).putShort(at + 4, (short) ((z << level) + inZ + (pz - z) * thick)).putShort(at + 6, (short) light);
            double shade = leaves ? LandSkin.leaf(side == 0, v == 1, drop, x, z, top)
                    : down ? .5 : side == 0 ? 1 : side < 3 ? .8 : .64;
            to.put(at + 8, (byte) Math.min(255, red * shade)).put(at + 9, (byte) Math.min(255, green * shade)).put(at + 10, (byte) Math.min(255, blue * shade)).put(at + 11, (byte) alpha);
            to.put(at + 12, (byte) kind).put(at + 13, (byte) face).putShort(at + 14, (short) blocks[kind]);
        }
    }
}
