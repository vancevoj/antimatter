package ee.vance.antimatter.terrain;

import org.lwjgl.system.MemoryUtil;

import java.util.Arrays;

/**
 * Build rectangles of whole, opaque block faces on a section worker. Every corner must agree
 * on color and light. Only the vanilla solid program can decode the repeated atlas rectangle.
 * The input stays intact until the upload accepts the alternate mesh.
 */
final class TileMesh {
    private static final int PLANES = 3 * 17;
    private static final int QUAD = 4 * 32;
    private static final ThreadLocal<TileMesh> LOCAL = ThreadLocal.withInitial(TileMesh::new);
    // One 16x16 grid for each used plane. Zero means empty, -1 means overlapping geometry.
    private final int[] cells = new int[PLANES * 256];
    // One bit per eligible square. Both partitions share the same material checks.
    private final int[] rows = new int[PLANES * 16];
    private final int[] remaining = new int[16];
    private final int[] forward = new int[256], backward = new int[256];
    private final int[] u = new int[PLANES * 256], v = new int[PLANES * 256];
    private final int[] planes = new int[PLANES];
    private final int[] counts = new int[PLANES];
    private final int[] outputs = new int[16384];
    private int used;

    private TileMesh() {}

    static boolean canPatch(String vertex, String fragment) {
        return vertex.contains("void main()") && vertex.contains("texCoord0 = UV0;")
                && fragment.contains("void main()") && fragment.contains("texture(Sampler0, texCoord0)");
    }

    // Decoded independently on both axes. Bits 0, 1..4, 5..8, 9..12 and 13..22 are
    // the endpoint, repeat count minus one, inset exponent, tile size exponent and tile index.
    static String vertex(String source) {
        return source.replace("void main()", "flat out vec4 amTile;\nvoid main()")
                .replace("texCoord0 = UV0;", """
                        texCoord0 = UV0;
                        amTile = vec4(0.0);
                        if (all(lessThanEqual(UV0, vec2(-4194304.0)))) {
                            ivec2 key = ivec2(-UV0 - vec2(4194304.0));
                            vec2 unit = exp2(-vec2((key >> 9) & ivec2(15)));
                            ivec2 inset = (key >> 5) & ivec2(15);
                            vec2 border = exp2(-vec2(inset)) * min(vec2(inset), vec2(1.0));
                            amTile = vec4((vec2(key >> 13) + border) * unit, (vec2(1.0) - 2.0 * border) * unit);
                            texCoord0 = vec2(key & ivec2(1)) * (vec2((key >> 1) & ivec2(15)) + 1.0);
                        }
                        """);
    }

    // Take derivatives before wrapping. A jump at a tile boundary must not select a coarser mip.
    static String fragment(String source) {
        return source.replace("void main()", """
                flat in vec4 amTile;
                vec4 amSampleTile(vec2 tc) {
                    bool tiled = amTile.z > 0.0;
                    vec2 scale = tiled ? amTile.zw : vec2(1.0);
                    vec2 uv = tiled ? amTile.xy + fract(tc) * scale : tc;
                    return textureGrad(Sampler0, uv, dFdx(tc) * scale, dFdy(tc) * scale);
                }
                void main()""").replace("texture(Sampler0, texCoord0)", "amSampleTile(texCoord0)");
    }

    private static float coord(long a, int axis) {
        return MemoryUtil.memGetFloat(a + axis * 4L);
    }

    /** Integer in the signed UV channel. The mantissa is exact even on GL 3.2. */
    static int texture(float start, float end) {
        if (!(start >= 0 && end >= 0 && start <= 1 && end <= 1) || start == end) return -1;
        float low = Math.min(start, end), high = Math.max(start, end);
        int level = -Math.getExponent(1.5f * (high - low));
        if (level < 0 || level > 10) return -1;
        int tiles = 1 << level;
        int index = (int) (low * tiles);
        float border = low * tiles - index;
        int shrink = border == 0 ? 0 : -Math.getExponent(border);
        if (border != 0 && (shrink < 3 || shrink > 15 || border != Math.scalb(1f, -shrink))) return -1;
        if (high * tiles != (index + 1) - border) return -1;
        return ((index << 8 | level << 4 | shrink) << 5) | (start > end ? 1 : 0);
    }

    /** First edge axis, or -1 unless this edge is one whole grid step. */
    private static int edge(long a, long b) {
        int axis = -1;
        for (int i = 0; i < 3; i++) {
            float origin = coord(a, i), end = coord(b, i);
            if (!(origin >= 0 && origin <= 16 && origin == (int) origin && end >= 0 && end <= 16 && end == (int) end)) return -1;
            if (end == origin) continue;
            if (axis != -1 || Math.abs(origin - end) != 1) return -1;
            axis = i;
        }
        return axis;
    }

    private void record(long p, int q) {
        int a = edge(p, p + 32), b = edge(p, p + 96);
        if (a < 0 || b < 0 || a == b) return;
        for (int k = 0; k < 3; k++) {
            if (coord(p + 64, k) != coord(p + 32, k) + coord(p + 96, k) - coord(p, k)) return;
        }
        int normal = 3 - a - b;
        int plane = normal * 17 + (int) coord(p, normal);
        int x = (normal + 1) % 3, y = (normal + 2) % 3;
        int pos = plane * 256 + 16 * (int) Math.min(coord(p, y), coord(p + 64, y))
                + (int) Math.min(coord(p, x), coord(p + 64, x));
        if (cells[pos] != 0) {
            cells[pos] = -1;
            rows[pos >>> 4] &= ~(1 << (pos & 15));
            return;
        }
        if (counts[plane]++ == 0) planes[used++] = plane;
        cells[pos] = -1;
        int color = MemoryUtil.memGetInt(p + 12), light = MemoryUtil.memGetInt(p + 24);
        int direction = MemoryUtil.memGetInt(p + 28) & 0xffffff;
        for (int k = 32; k < QUAD; k += 32) {
            if (MemoryUtil.memGetInt(p + k + 12) != color || MemoryUtil.memGetInt(p + k + 24) != light
                    || (MemoryUtil.memGetInt(p + k + 28) & 0xffffff) != direction) return;
        }
        float u0 = coord(p, 4), v0 = coord(p, 5), u2 = coord(p + 64, 4), v2 = coord(p + 64, 5);
        boolean firstU = coord(p + 32, 4) == u2;
        if (coord(p + 32, 4) != (firstU ? u2 : u0) || coord(p + 32, 5) != (firstU ? v0 : v2)
                || coord(p + 96, 4) != (firstU ? u0 : u2) || coord(p + 96, 5) != (firstU ? v2 : v0)) return;
        int tx = texture(u0, u2), ty = texture(v0, v2);
        if (tx < 0 || ty < 0) return;
        // Match winding, both edge directions and UV orientation before joining a neighbor.
        int order = (a == x ? 1 : 0) | (coord(p, x) > coord(p + 64, x) ? 2 : 0)
                | (coord(p, y) > coord(p + 64, y) ? 4 : 0) | (firstU ? 8 : 0);
        u[pos] = tx | order << 24;
        v[pos] = ty;
        cells[pos] = q + 1;
        rows[pos >>> 4] |= 1 << (pos & 15);
    }

    private boolean same(long base, int src, int dst) {
        if (cells[dst] <= 0 || u[src] != u[dst] || v[src] != v[dst]) return false;
        long a = base + (long) (cells[src] - 1) * QUAD, b = base + (long) (cells[dst] - 1) * QUAD;
        return MemoryUtil.memGetInt(a + 12) == MemoryUtil.memGetInt(b + 12)
                && MemoryUtil.memGetInt(a + 24) == MemoryUtil.memGetInt(b + 24)
                && ((MemoryUtil.memGetInt(a + 28) ^ MemoryUtil.memGetInt(b + 28)) & 0xffffff) == 0;
    }

    // Scanning a T from the stem splits the long bar in two. Try both row
    // orders and retain the smaller partition, using the same corner for UVs.
    private int partition(long base, int plane, int step, int[] rectangles) {
        System.arraycopy(rows, plane * 16, remaining, 0, 16);
        int count = 0;
        for (int row = step > 0 ? 0 : 15; row >= 0 && row < 16; row += step) {
            while (remaining[row] != 0) {
                int col = Integer.numberOfTrailingZeros(remaining[row]);
                int root = plane * 256 + row * 16 + col;
                int w = 1, h = 1;
                int run = Integer.numberOfTrailingZeros(~(remaining[row] >>> col));
                while (w < run && same(base, root, root + w)) w++;
                int mask = ((1 << w) - 1) << col;
                extend: for (int y = row + step; y >= 0 && y < 16; y += step) {
                    if ((remaining[y] & mask) != mask) break;
                    int line = root + (y - row) * 16;
                    for (int k = 0; k < w; k++)
                        if (!same(base, root, line + k)) break extend;
                    h++;
                }
                int top = step > 0 ? row : row - h + 1;
                for (int y = top; y < top + h; y++) remaining[y] &= ~mask;
                // Low 14 bits identify the plane and cell. Each dimension uses 5 bits.
                rectangles[count++] = (plane * 256 + top * 16 + col) | w << 14 | h << 19;
            }
        }
        return count;
    }

    private int reduce(long base, int[] outputs) {
        int removed = 0;
        for (int n = 0; n < used; n++) {
            int plane = planes[n];
            if (counts[plane] < 2) continue;
            int first = partition(base, plane, 1, forward);
            int second = first > 1 ? partition(base, plane, -1, backward) : first;
            int[] best = second < first ? backward : forward;
            for (int r = 0; r < Math.min(first, second); r++) {
                int rect = best[r], i = rect & 0x3fff;
                int w = rect >>> 14 & 31, h = rect >>> 19;
                if (w * h == 1) continue;
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    outputs[cells[i + y * 16 + x] - 1] = -1;
                }
                outputs[cells[i] - 1] = rect;
                removed += w * h - 1;
            }
        }
        return removed;
    }

    private void emit(long dst, long src, int rect) {
        int cell = rect & 0x3fff;
        int normal = cell / 256 / 17;
        int x = (normal + 1) % 3, y = (normal + 2) % 3;
        int w = rect >>> 14 & 31, h = rect >>> 19;
        int order = u[cell] >>> 24;
        boolean firstU = (order & 8) != 0, horizontalU = firstU == ((order & 1) != 0);
        int tx = (u[cell] & 0xffffff) | ((horizontalU ? w : h) - 1) << 1;
        int ty = v[cell] | ((horizontalU ? h : w) - 1) << 1;
        MemoryUtil.memCopy(src, dst, QUAD);
        for (int i = 0; i < 4; i++) {
            long p = dst + i * 32L;
            if (coord(src + 32L * i, x) > (cell & 15)) MemoryUtil.memPutFloat(p + 4L * x, (cell & 15) + w);
            if (coord(src + 32L * i, y) > (cell >> 4 & 15)) MemoryUtil.memPutFloat(p + 4L * y, (cell >> 4 & 15) + h);
            boolean flipU = i == 2 || i == (firstU ? 1 : 3);
            boolean flipV = i == 2 || i == (firstU ? 3 : 1);
            MemoryUtil.memPutFloat(p + 16, -(4194304 + (tx ^ (flipU ? 1 : 0))));
            MemoryUtil.memPutFloat(p + 20, -(4194304 + (ty ^ (flipV ? 1 : 0))));
        }
    }

    /** No intermediate vertex copy on a miss. Keep the original available across pack and format changes. */
    static MeshPrep.Info prepare(long src, int quads, int layer, int slot, int format) {
        if (quads < 8 || quads > 16383) return null;
        TileMesh work = LOCAL.get();
        try {
            for (int q = 0; q < quads; q++) work.record(src + (long) QUAD * q, q);
            if (work.used == 0) return null;
            int[] outputs = work.outputs;
            Arrays.fill(outputs, 0, quads, 0);
            int removed = work.reduce(src, outputs);
            if (removed < 4 || removed * 10 < quads) return null;
            int count = (quads - removed) * 4;
            long copy = MemoryUtil.nmemAllocChecked((long) count * 32);
            try {
                long dst = copy;
                for (int q = 0; q < quads; q++) {
                    if (outputs[q] < 0) continue;
                    long face = src + QUAD * (long) q;
                    if (outputs[q] == 0) MemoryUtil.memCopy(face, dst, QUAD);
                    else work.emit(dst, face, outputs[q]);
                    dst += QUAD;
                }
                MeshPrep.Info info = MeshPrep.prepare(copy, count, false, layer, slot, format, false, null, true);
                info.tileVertices = count;
                info.tiles = copy;
                copy = 0;
                return info;
            } finally {
                if (copy != 0) MemoryUtil.nmemFree(copy);
            }
        } finally {
            while (work.used > 0) {
                int plane = work.planes[--work.used];
                Arrays.fill(work.cells, plane * 256, plane * 256 + 256, 0);
                Arrays.fill(work.rows, plane * 16, plane * 16 + 16, 0);
                work.counts[plane] = 0;
            }
        }
    }
}
