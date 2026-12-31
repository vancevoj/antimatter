package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.core.Feature;
import org.lwjgl.system.MemoryUtil;

/**
 * What happens to a section mesh before its GL upload, on the worker thread that built it (or on the render thread
 * when the worker could not, for example a mesh made before the store started). Everything here is exact:
 * <ul>
 *   <li>slot: the section's place in its region, written into each vertex (vanilla's padding byte);</li>
 *   <li>facing bins (terrain.faceSkip): the side each quad faces, in vanilla's order (nothing moves), so the draw can
 *       leave out quads facing away from the camera. Unclassified quads are always drawn. The optional
 *       FaceBands path can also recognize vertical diagonal cards;</li>
 *   <li>bounds: exact box of the mesh's vertices (occlusion);</li>
 *   <li>compact: 32 to 16, 20, 24 or 28 bytes per vertex in the upload destination (Normal dropped, light coordinates clamped to 0..255, which
 *       vanilla's light map lookup cannot tell apart). The fixed point layouts round positions off the 1/1024 grid
 *       unless exact positions are wanted (antimatter.compactVertex.exact, or a shader host decoding compact pack
 *       vertices), which keeps those sections' float positions: at 24 bytes with the atlas coordinates as exact
 *       unsigned shorts ({@link #compactOffGrid}), else at 28 bytes ({@link CompactVertex}).</li>
 * </ul>
 * The 7 facing bins with the extreme plane per bin follow Horizon's mesher (mesher/sides.rs, MIT).
 */
public final class MeshPrep {
    /** Bins: 0 unassigned, 1 down (-Y), 2 up (+Y), 3 north (-Z), 4 south (+Z), 5 west (-X), 6 east (+X). */
    public static final int BINS = 7;
    private static final int BLOCK_STRIDE = 32;

    public static final class Info {
        int format;
        int slot;
        /** Per bin: the plane closest to being front-facing (min for + sides, max for - sides), section relative. */
        float[] planes;
        /** min x, y, z, max x, y, z relative to the section origin, null when not computed. */
        float[] bounds;
        /** Facing bin of every quad in vanilla's order (terrain.faceSkip), or null. */
        byte[] qbins;
        int present;
        /** Offset of the prepared vertices in the upload staging buffer, -1 = not staged (or already used). */
        volatile int staging = -1;
        int stagedBytes;
        Object stagingOwner;
        /** A compact worker upload never replaces the original BLOCK vertices in the mesh. */
        boolean compactOnCopy;
        boolean small;
        boolean floatUV;
        /** Fixed point layout with positions off the 1/1024 grid: they decode rounded (CompactVertex). */
        boolean rounded;
        /** Positions off the grid kept as floats in the 28 byte layout (exact positions, see {@link #gridCheck}). */
        boolean wide;
        /** Positions off the grid kept as floats in the 24 byte layout, atlas coordinates as exact shorts ({@link #compactOffGrid}). */
        boolean offGrid;

        int stride() {
            return small ? (floatUV ? 20 : 16) : offGrid ? 24 : wide ? 28 : Terrain.strideOf(format);
        }

        /** The base stream (and pool) of this layout: 0 regular, 1 small, 2 float positions at 28 bytes, 3 at 24 bytes. */
        int baseStream() {
            return small ? 1 : offGrid ? 3 : wide ? 2 : 0;
        }

        void encode(long source, long target, int count, int newSlot) {
            if (count > 0 && format != Terrain.FORMAT_BLOCK && CompactVertex.wantSample()) {
                CompactVertex.encodeChecked(this, source, target, count, newSlot);
            } else encodeOnly(source, target, count, newSlot);
        }

        void encodeOnly(long source, long target, int count, int newSlot) {
            if (small) compactSmall(source, target, count, newSlot, floatUV);
            else if (offGrid) compactOffGrid(source, target, count, newSlot);
            else if (wide) compact(source, target, count, newSlot);
            else compact(source, target, count, newSlot, format);
        }

        void updateSlot(long addr, int count, int newSlot) {
            if (small || offGrid) {
                long step = stride(), at = small ? 11 : OFF_GRID_SLOT;
                for (int i = 0; i < count; i++) MemoryUtil.memPutByte(addr + i * step + at, (byte) newSlot);
            } else patchSlot(addr, count, wide ? Terrain.FORMAT_COMPACT : format, newSlot);
        }

        /** Alternate solid vertices for repeated textures. The input mesh stays in the original layout. */
        long tiles;
        int tileVertices;
        /**
         * The pack stream records of the vertices ({@link ExtVertex}, native memory freed when the mesh closes), 0 none:
         * made while a shader pack is selected, uploaded into the page's side buffer.
         */
        volatile long side;
        /** The side records carry the mesher's per quad data (false: made from a mesh compiled before the pack stream). */
        boolean recorded;
        /** Layout of {@link #side}: the store's current pack stream layout, or its full fallback ({@link ExtVertex#FULL_SCALED}). */
        ExtVertex.Layout sideLayout;

        /** Frees the pack stream records (idempotent; the mesh's close calls it). */
        synchronized void freeSide() {
            if (tiles != 0) {
                MemoryUtil.nmemFree(tiles);
                tiles = 0;
            }
            long e = side;
            side = 0;
            if (e != 0) {
                MemoryUtil.nmemFree(e);
            }
        }
    }

    private MeshPrep() {
    }

    static Info prepare(MeshData mesh, int layer, int slot, int format, boolean side) {
        int[] quadInfo = mesh instanceof TerrainMesh tm ? tm.antimatter$ext() : null;
        return prepare(MemoryUtil.memAddress(mesh.vertexBuffer()), mesh.drawState().vertexCount(), mesh.indexBuffer() != null,
                layer, slot, format, side, quadInfo);
    }

    /**
     * Works on vanilla BLOCK vertices at {@code a}. {@code side}: also
     * the pack stream records (a shader pack is selected); {@code quadInfo}: the mesher's block of every quad for them,
     * null when it did not record them.
     */
    static Info prepare(long a, int vertices, boolean indexed, int layer, int slot, int format, boolean side, int[] quadInfo) {
        return prepare(a, vertices, indexed, layer, slot, format, side, quadInfo, false);
    }

    static Info prepare(long a, int vertices, boolean indexed, int layer, int slot, int format, boolean side, int[] quadInfo,
                        boolean worker) {
        Info info = new Info();
        info.format = format;
        info.slot = slot;
        if (layer < Terrain.orderFree.length && Terrain.orderFree[layer] && !indexed && vertices % 4 == 0 && vertices >= 8) {
            if (Feature.TERRAIN_FACE_SKIP.on() || faceSkipSeen) {
                faceSkipSeen = true; // keeps the bins while the switch flips at run time, so no rebuild is needed
                // A cutout layer can contain hundreds of paired plant faces. Keep the same
                // axial bins and add just the four diagonals, without splitting into bands.
                boolean cards = !side && !FaceBands.ENABLED && layer != Terrain.solidIndex && vertices >= 96;
                quadBins(a, vertices / 4, info, FaceBands.ENABLED && !side, cards);
                if (!side && !FaceBands.ENABLED && layer == Terrain.solidIndex
                        && vertices >= 512 && info.qbins != null) {
                    info.present = SolidInterior.mark(a, info.qbins, info.present);
                }
            }
        }
        // translucent (sorted own indices): the same bins, so the sorted list can leave out quads facing away
        if (layer < Terrain.reverse.length && Terrain.reverse[layer] && indexed && vertices % 4 == 0 && vertices >= 8
                && (Feature.TERRAIN_FACE_SKIP.on() || faceSkipSeen)) {
            faceSkipSeen = true;
            quadBins(a, vertices / 4, info, false);
        }
        // Classification already visited every corner. Only meshes without a face
        // pass need to walk their positions separately.
        if (info.bounds == null) info.bounds = bounds(a, vertices);
        if (info.bounds != null) {
            for (float edge : info.bounds) {
                if (!Float.isFinite(edge)) {
                    info.bounds = null;
                    break;
                }
            }
        }
        if (format == Terrain.FORMAT_FIXED && vertices > 0) {
            if (info.bounds == null) throw new IllegalArgumentException("Nonfinite section position");
            for (float edge : info.bounds) {
                if (Math.abs(edge) > 32767) throw new IllegalArgumentException("Section exceeds fixed-point range");
            }
        }
        if (format != Terrain.FORMAT_BLOCK) {
            info.compactOnCopy = worker;
            // with a pack stream the base is fixed point only for a host that decodes it (Terrain.packCompactHost):
            // UV2 and Normal then come from the pack stream (or UV2 from the base where its light bytes hold it exactly)
            if (format == Terrain.FORMAT_FIXED && vertices > 0 && layer < Terrain.orderFree.length) {
                // Flowing water often shares a section with still water.
                // Use the same layout so a resort never splits them into more draws.
                info.floatUV = indexed && Terrain.reverse[layer];
                info.small = (info.floatUV || !indexed && Terrain.orderFree[layer])
                        && fitsSmall(a, vertices, info.bounds, info.floatUV);
            }
            if (format == Terrain.FORMAT_FIXED && vertices > 0) gridCheck(info, a, vertices);
        }
        if (side) {
            long full = ExtVertex.widen(a, vertices, quadInfo); // before compact: it reads Normal and the exact UV2
            ExtVertex.Layout want = Terrain.sideLayout(layer);
            ExtVertex.Layout to = want;
            // a mean UV off the 2^-16 grid: this section keeps the full record (mean UV times 2^16, same program)
            if (!want.full() && want.midTex >= 0 && !ExtVertex.midTexFitsShort(full, vertices)) to = ExtVertex.FULL_SCALED;
            else if (!want.full() && CompactVertex.PACK_DEDUP && format != Terrain.FORMAT_BLOCK && vertices > 0) {
                // what the base stream already holds bit for bit is not stored twice
                to = want.dedup(lightInBase(a, vertices, info.small), want.color >= 0 && colorInBase(a, full, vertices));
            }
            info.side = CompactVertex.convertSide(full, vertices, to, a, info);
            info.sideLayout = to;
            info.recorded = quadInfo != null;
        }
        if (format != Terrain.FORMAT_BLOCK) {
            if (!worker) info.encode(a, a, vertices, slot);
        } else {
            patchSlot(a, vertices, format, slot);
        }
        return info;
    }

    // ---------------------------------------------------------------- pack dedup

    /** Light clamp of the small layouts: block light keeps 0..255 with pack dedup (vanilla's lookup clamps it anyway). */
    static int smallBlockMin() {
        return CompactVertex.PACK_DEDUP ? 0 : 8;
    }

    static int smallBlockMax() {
        return CompactVertex.PACK_DEDUP ? 255 : 248;
    }

    /**
     * Sky light of the small layouts stays in [8, 248]: the light short is Position.w there and must stay above 1024 in
     * magnitude ({@link CompactVertex#fixedSource}), so sky light below 8 is clamped and never read exactly.
     */
    static final int SMALL_SKY_MIN = 8, SMALL_SKY_MAX = 248;

    /**
     * Every UV2 of {@code count} BLOCK vertices at {@code a} is what the compact base layout stores in its light bytes
     * (location 3, two unsigned bytes as integers): in [0, 255] (block light in the small layouts with pack dedup, every
     * light in the others), sky light of the small layouts in [8, 248]. The pack can then read UV2 from the base stream.
     */
    static boolean lightInBase(long a, int count, boolean small) {
        int bMin = small ? smallBlockMin() : 0, bMax = small ? smallBlockMax() : 255;
        int sMin = small ? SMALL_SKY_MIN : 0, sMax = small ? SMALL_SKY_MAX : 255;
        for (long p = a + 24, end = a + 32L * count; p < end; p += 32) {
            int block = MemoryUtil.memGetShort(p), sky = MemoryUtil.memGetShort(p + 2);
            if (block < bMin || block > bMax || sky < sMin || sky > sMax) return false;
        }
        return true;
    }

    /**
     * Every pack colour of the {@code count} full pack records at {@code full} equals the colour of its BLOCK vertex at
     * {@code a} as the base stream gives it (RGBA bytes; the small layouts drop alpha, which they only take when it is
     * 255 ({@link #fitsSmall}), and it reads as 1.0). Fluid tops and untinted flat lit up faces without smooth lighting:
     * no face shade, no smooth lighting, so the pack's colour is vanilla's.
     */
    static boolean colorInBase(long a, long full, int count) {
        for (int i = 0; i < count; i++) {
            if (MemoryUtil.memGetInt(full + (long) ExtVertex.STRIDE * i + ExtVertex.COLOR) != MemoryUtil.memGetInt(a + 32L * i + 12)) return false;
        }
        return true;
    }

    /** Byte offset of the colour in a compact base vertex of {@code stride} bytes ({@code offGrid}: base stream 3). */
    static int baseColorOffset(int stride, boolean offGrid) {
        if (offGrid && stride == 24) return OFF_GRID_COLOR;
        return stride == 16 || stride == 20 || stride == 24 ? 8 : 12;
    }

    /** Colour components the base binds: 3 in the small layouts (their alpha byte is the slot), else 4. */
    static int baseColorComponents(int stride, boolean offGrid) {
        return !offGrid && (stride == 16 || stride == 20) ? 3 : 4;
    }

    /** Byte offset of the block light byte (sky light follows) in a compact base vertex, as location 3 reads it. */
    static int baseLightOffset(int stride, boolean offGrid) {
        if (offGrid && stride == 24) return OFF_GRID_LIGHT;
        return stride == 16 || stride == 20 ? 6 : stride - 4;
    }

    /**
     * What the compact base vertex at {@code v} ({@code stride} bytes) gives a pack reading UV2 and the colour from it:
     * block light, sky light (integers), and the colour as four bytes (alpha 255 where the layout has none).
     */
    static int[] baseSeen(long v, int stride, boolean offGrid) {
        int lo = baseLightOffset(stride, offGrid), co = baseColorOffset(stride, offGrid);
        int color = MemoryUtil.memGetInt(v + co);
        if (baseColorComponents(stride, offGrid) == 3) color |= 0xFF000000;
        return new int[]{MemoryUtil.memGetByte(v + lo) & 255, MemoryUtil.memGetByte(v + lo + 1) & 255, color};
    }

    /**
     * Fixed point layouts: positions off the 1/1024 grid (plant offsets, cross models, vines, fluid heights) are
     * rounded by default, or kept as floats when exact positions are wanted: in the 24 byte layout when every atlas
     * coordinate is an exact unsigned short times 2^-16 ({@link #compactOffGrid}, antimatter.offgridCompact), else in
     * the 28 byte layout the same shader reads with w = 1. Either way the whole section: splitting a section's quads
     * into an on-grid and an off-grid stream would change their draw order, which decides the pixel wherever two quads
     * of the section produce the same depth (coplanar overlays, edges), so it is not exact.
     */
    static void gridCheck(Info info, long a, int vertices) {
        if (CompactVertex.exactPositions(a, vertices, info.small)) return;
        if (CompactVertex.exact()) {
            info.small = false;
            if (CompactVertex.OFF_GRID && uvFitsShort(a, vertices)) info.offGrid = true;
            else info.wide = true;
        } else info.rounded = true;
    }

    /**
     * Every atlas coordinate of {@code count} BLOCK vertices at {@code a} times 2^16 is an integer in [0, 65535] and not
     * negative zero (which would decode as +0, not bit for bit): {@link ExtVertex#shortExact}.
     */
    static boolean uvFitsShort(long a, int count) {
        for (long p = a, end = a + 32L * count; p < end; p += 32) {
            if (!ExtVertex.shortExact(MemoryUtil.memGetFloat(p + 16)) || !ExtVertex.shortExact(MemoryUtil.memGetFloat(p + 20))) return false;
        }
        return true;
    }

    static void patchSlot(long a, int vertices, int format, int slot) {
        byte b = (byte) slot;
        if (format != Terrain.FORMAT_BLOCK) {
            for (int i = 0; i < vertices; i++) {
                MemoryUtil.memPutByte(a + (long) Terrain.strideOf(format) * (i + 1) - 2, b);
            }
        } else {
            for (int i = 0; i < vertices; i++) {
                MemoryUtil.memPutByte(a + 32L * i + 31, b);
            }
        }
    }

    // Only omit alpha when it is constant. Atlas coordinates must round-trip
    // exactly, including the inset at the edge of each sprite.
    static boolean fitsSmall(long a, int count, float[] bounds) {
        return fitsSmall(a, count, bounds, false);
    }

    static boolean fitsSmall(long a, int count, float[] bounds, boolean floatUV) {
        for (float edge : bounds) if (!(Math.abs(edge) < 31.9995f)) return false;
        for (long p = a, end = a + 32L * count; p < end; p += 32) {
            if (MemoryUtil.memGetByte(p + 15) != -1) return false;
            float u = MemoryUtil.memGetFloat(p + 16) * 65536f;
            float v = MemoryUtil.memGetFloat(p + 20) * 65536f;
            if (floatUV) {
                if (!Float.isFinite(u) || !Float.isFinite(v)) return false;
            } else if (u != ((int) u & 65535) || v != ((int) v & 65535)) return false;
        }
        return true;
    }

    static void compactSmall(long a, long target, int count, int slot, boolean floatUV) {
        long step = floatUV ? 20 : 16;
        for (int i = 0; i < count; i++) {
            long src = a + 32L * i, dst = target + step * i;
            int x = Math.round(MemoryUtil.memGetFloat(src) * 1024f) & 65535;
            int y = Math.round(MemoryUtil.memGetFloat(src + 4) * 1024f) & 65535;
            int z = Math.round(MemoryUtil.memGetFloat(src + 8) * 1024f) & 65535;
            int rgb = MemoryUtil.memGetInt(src + 12) & 0xffffff;
            // The vertex program divides compact UVs by 2^16.
            // Preserve the complete mantissa on sorted layers.
            float u = MemoryUtil.memGetFloat(src + 16) * 65536f;
            float v = MemoryUtil.memGetFloat(src + 20) * 65536f;
            // Stock light sampling already clamps both inputs. As a signed
            // short these bytes can never equal a regular position divisor.
            int block = Math.clamp(MemoryUtil.memGetShort(src + 24), smallBlockMin(), smallBlockMax());
            int sky = Math.clamp(MemoryUtil.memGetShort(src + 26), SMALL_SKY_MIN, SMALL_SKY_MAX);
            MemoryUtil.memPutLong(dst, x | (long) y << 16 | (long) z << 32 | (long) block << 48 | (long) sky << 56);
            MemoryUtil.memPutInt(dst + 8, rgb | slot << 24);
            if (floatUV) {
                MemoryUtil.memPutFloat(dst + 12, u);
                MemoryUtil.memPutFloat(dst + 16, v);
            } else MemoryUtil.memPutInt(dst + 12, (int) u | (int) v << 16);
        }
    }

    /** Byte offsets in the 24 byte float position layout ({@link #compactOffGrid}). */
    static final int OFF_GRID_LIGHT = 12, OFF_GRID_SLOT = 14, OFF_GRID_COLOR = 16, OFF_GRID_UV = 20;
    /**
     * Top byte of the 24 byte float position layout's light word, which the vertex shader reads as Position.w: with it
     * the word is a positive finite float of at least 2^31 (exponent 158 or 159 by the slot's top bit), above any w of
     * the other layouts (1, a power of two up to 1024, or a light short of magnitude up to 32768).
     */
    static final int OFF_GRID_TAG = 0x4F;

    /**
     * 24 bytes for a section with positions off the 1/1024 grid whose atlas coordinates fit exact unsigned shorts
     * ({@link #uvFitsShort}): float x, y, z (bit for bit), then block light, sky light (clamped to 0..255 as in the 28
     * byte layout), slot and {@link #OFF_GRID_TAG}, then colour (RGBA), then u, v times 2^16 as unsigned shorts. The
     * shader reads Position as four floats, so w is the light word: above 65536 it divides by 1 and scales UV0 by 2^-16
     * ({@link CompactVertex#fixedSource}). The destination can be the input itself: each vertex is read before writing.
     */
    static void compactOffGrid(long a, long target, int vertices, int slot) {
        for (int i = 0; i < vertices; i++) {
            long src = a + 32L * i, dst = target + 24L * i;
            long xy = MemoryUtil.memGetLong(src);
            int z = MemoryUtil.memGetInt(src + 8);
            int color = MemoryUtil.memGetInt(src + 12);
            int u = (int) (MemoryUtil.memGetFloat(src + 16) * 65536f);
            int v = (int) (MemoryUtil.memGetFloat(src + 20) * 65536f);
            int block = Math.clamp(MemoryUtil.memGetShort(src + 24), 0, 255);
            int sky = Math.clamp(MemoryUtil.memGetShort(src + 26), 0, 255);
            MemoryUtil.memPutLong(dst, xy);
            MemoryUtil.memPutInt(dst + 8, z);
            MemoryUtil.memPutInt(dst + OFF_GRID_LIGHT, block | sky << 8 | (slot & 0xFF) << 16 | OFF_GRID_TAG << 24);
            MemoryUtil.memPutInt(dst + OFF_GRID_COLOR, color);
            MemoryUtil.memPutInt(dst + OFF_GRID_UV, u & 65535 | v << 16);
        }
    }

    static void compact(long a, long target, int vertices, int slot, int format) {
        if (format != Terrain.FORMAT_FIXED) {
            compact(a, target, vertices, slot);
            return;
        }
        for (int i = 0; i < vertices; i++) {
            long src = a + 32L * i, dst = target + 24L * i;
            float fx = MemoryUtil.memGetFloat(src);
            float fy = MemoryUtil.memGetFloat(src + 4);
            float fz = MemoryUtil.memGetFloat(src + 8);
            // The denominator travels with the vertex. A 3-component floating
            // attribute supplies w=1 when the same shader draws the old layout.
            int scale = 1024;
            while (scale > 1 && (Math.abs(fx) * scale > 32767 || Math.abs(fy) * scale > 32767
                    || Math.abs(fz) * scale > 32767)) scale >>= 1;
            int x = Math.round(fx * scale) & 65535;
            int y = Math.round(fy * scale) & 65535;
            int z = Math.round(fz * scale) & 65535;
            int color = MemoryUtil.memGetInt(src + 12);
            long uv = MemoryUtil.memGetLong(src + 16);
            int u = Math.clamp(MemoryUtil.memGetShort(src + 24), 0, 255);
            int v = Math.clamp(MemoryUtil.memGetShort(src + 26), 0, 255);
            MemoryUtil.memPutLong(dst, x | ((long) y << 16) | ((long) z << 32) | ((long) scale << 48));
            MemoryUtil.memPutInt(dst + 8, color);
            MemoryUtil.memPutLong(dst + 12, uv);
            MemoryUtil.memPutInt(dst + 20, u | v << 8 | (slot & 0xff) << 16);
        }
    }

    /** The destination can be a separate mapping or the input itself. Each input is read before writing. */
    static void compact(long a, long target, int vertices, int slot) {
        for (int i = 0; i < vertices; i++) {
            long src = a + 32L * i;
            long dst = target + 28L * i;
            long p01 = MemoryUtil.memGetLong(src);
            long zAndColor = MemoryUtil.memGetLong(src + 8);
            long uv = MemoryUtil.memGetLong(src + 16);
            int u = MemoryUtil.memGetShort(src + 24);
            int v = MemoryUtil.memGetShort(src + 26);
            u = u < 0 ? 0 : Math.min(u, 255);
            v = v < 0 ? 0 : Math.min(v, 255);
            MemoryUtil.memPutLong(dst, p01);
            MemoryUtil.memPutLong(dst + 8, zAndColor);
            MemoryUtil.memPutLong(dst + 16, uv);
            MemoryUtil.memPutInt(dst + 24, u | v << 8 | (slot & 0xFF) << 16);
        }
    }

    /** terrain.faceSkip has been on this session: quad bins are kept from then on. */
    static volatile boolean faceSkipSeen;

    private static float[] emptyBounds() {
        float hi = Float.POSITIVE_INFINITY;
        return new float[]{hi, hi, hi, -hi, -hi, -hi};
    }

    private static void include(float[] box, float x, float y, float z) {
        // NaN must invalidate the box even if every other corner was finite.
        box[0] = Math.min(box[0], x);
        box[1] = Math.min(box[1], y);
        box[2] = Math.min(box[2], z);
        box[3] = Math.max(box[3], x);
        box[4] = Math.max(box[4], y);
        box[5] = Math.max(box[5], z);
    }

    private static float[] bounds(long a, int vertices) {
        float[] box = emptyBounds();
        for (int i = 0; i < vertices; i++) {
            long p = a + 32L * i;
            include(box, MemoryUtil.memGetFloat(p), MemoryUtil.memGetFloat(p + 4), MemoryUtil.memGetFloat(p + 8));
        }
        return box;
    }

    /**
     * Facing bin of each quad, in vanilla order, with the extreme visible plane of each bin.
     * Nothing moves. Ordinary and extended section layers can coexist during reloads.
     */
    static void quadBins(long a, int quads, Info info, boolean bands) {
        quadBins(a, quads, info, bands, false);
    }

    static void quadBins(long a, int quads, Info info, boolean bands, boolean cards) {
        float[] planes = new float[bands ? FaceBands.BINS : cards ? FaceBands.DIRECTIONS + 1 : BINS];
        for (int b = 1; b < planes.length; b++) {
            planes[b] = (b & 1) == 0 ? Float.POSITIVE_INFINITY : Float.NEGATIVE_INFINITY;
        }
        float[] box = emptyBounds();
        byte[] qb = new byte[quads];
        int present = 0;
        for (int q = 0; q < quads; q++) {
            long p = a + 128L * q;
            int b = classify(p, bands || cards, box);
            if (b != 0) {
                float k = b <= 6 ? MemoryUtil.memGetFloat(p + (b <= 2 ? 4 : b <= 4 ? 8 : 0))
                        : MemoryUtil.memGetFloat(p) + (b <= 8 ? -1 : 1) * MemoryUtil.memGetFloat(p + 8);
                if (bands) b = FaceBands.band(b, k);
                qb[q] = (byte) b;
                if ((b & 1) == 0) {
                    planes[b] = Math.min(planes[b], k);
                } else {
                    planes[b] = Math.max(planes[b], k);
                }
            }
            present |= 1 << b;
        }
        info.bounds = box;
        if ((present & ~1) != 0) {
            info.present = present;
            info.qbins = qb;
            info.planes = planes;
        }
    }

    /**
     * Facing bin of one quad. Axis bins need all four corners exactly on one axis plane and both triangles (0 1 2 and
     * 2 3 0, vanilla's quad split) wound the same way, so the GPU's own back-face test decides the same for every
     * fragment the quad can produce. A zero-area triangle produces no fragments and does not vote.
     */
    private static int classify(long p, boolean bands, float[] box) {
        float x0 = MemoryUtil.memGetFloat(p), y0 = MemoryUtil.memGetFloat(p + 4), z0 = MemoryUtil.memGetFloat(p + 8);
        float x1 = MemoryUtil.memGetFloat(p + 32), y1 = MemoryUtil.memGetFloat(p + 36), z1 = MemoryUtil.memGetFloat(p + 40);
        float x2 = MemoryUtil.memGetFloat(p + 64), y2 = MemoryUtil.memGetFloat(p + 68), z2 = MemoryUtil.memGetFloat(p + 72);
        float x3 = MemoryUtil.memGetFloat(p + 96), y3 = MemoryUtil.memGetFloat(p + 100), z3 = MemoryUtil.memGetFloat(p + 104);
        include(box, x0, y0, z0);
        include(box, x1, y1, z1);
        include(box, x2, y2, z2);
        include(box, x3, y3, z3);
        if (y0 == y1 && y1 == y2 && y2 == y3) {
            // normal y of (v1 - v0) x (v2 - v0): a.z * b.x - a.x * b.z
            return vote(cross(z1 - z0, x1 - x0, z2 - z0, x2 - x0), cross(z3 - z2, x3 - x2, z0 - z2, x0 - x2), 2, 1);
        }
        if (z0 == z1 && z1 == z2 && z2 == z3) {
            // normal z: a.x * b.y - a.y * b.x
            return vote(cross(x1 - x0, y1 - y0, x2 - x0, y2 - y0), cross(x3 - x2, y3 - y2, x0 - x2, y0 - y2), 4, 3);
        }
        if (x0 == x1 && x1 == x2 && x2 == x3) {
            // normal x: a.y * b.z - a.z * b.y
            return vote(cross(y1 - y0, z1 - z0, y2 - y0, z2 - z0), cross(y3 - y2, z3 - z2, y0 - y2, z0 - z2), 6, 5);
        }
        return bands ? FaceBands.card(x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3) : 0;
    }

    /** First component of a 2D cross product in double: a.u * b.v - a.v * b.u. Exact for block-grid floats. */
    private static double cross(float au, float av, float bu, float bv) {
        return (double) au * bv - (double) av * bu;
    }

    private static final double SLIVER = 1e-6;

    private static int vote(double t1, double t2, int plus, int minus) {
        int s1 = t1 > SLIVER ? 1 : t1 < -SLIVER ? -1 : t1 == 0 ? 0 : 2;
        int s2 = t2 > SLIVER ? 1 : t2 < -SLIVER ? -1 : t2 == 0 ? 0 : 2;
        if (s1 == 2 || s2 == 2) {
            return 0; // a sliver: rounding could flip the GPU's decision, keep it always drawn
        }
        int s = s1 != 0 ? s1 : s2;
        if (s == 0 || (s1 != 0 && s2 != 0 && s1 != s2)) {
            return 0;
        }
        return s > 0 ? plus : minus;
    }
}
