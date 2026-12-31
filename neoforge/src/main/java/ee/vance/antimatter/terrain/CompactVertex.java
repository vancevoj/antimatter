package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Log;
import org.lwjgl.system.MemoryUtil;

import java.util.Locale;

/**
 * Compact terrain vertices: the exactness test, the counters and a one-time self-check.
 *
 * <p>The layouts themselves live in {@link MeshPrep} (16, 20, 24 and 28 bytes in place of vanilla's 32). Colour, atlas
 * coordinates and the slot are stored bit for bit; light is clamped to [8, 248], which vanilla's light map lookup
 * ({@code clamp(uv / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))}) cannot tell apart, and Normal is dropped only for
 * shaders that never read it ({@code TerrainShaders.compactSafe}). Positions in the 16, 20 and 24 byte layouts are
 * signed 16 bit fixed point divided by a power of two in the vertex shader: exact for every coordinate that is a
 * multiple of 1/1024 block (all block grid sixteenths), rounded to the nearest 1/1024 otherwise (plant offsets, cross
 * models, vines, fluid heights).
 */
public final class CompactVertex {
    /** Sections with positions off the 1/1024 grid keep float positions (28 bytes) instead of rounding. */
    static boolean EXACT = false;
    /**
     * Exact float positions take the 24 byte layout when the section's atlas coordinates are exact unsigned shorts
     * ({@code MeshPrep.compactOffGrid}).
     */
    static boolean OFF_GRID = true;
    /**
     * Pack dedup (default on): a packed pack stream does not store what the section's base stream already holds bit for
     * bit: UV2 where every light value fits the base layout's light bytes unclamped, the pack's colour where it equals
     * every base colour ({@code MeshPrep.lightInBase}, {@code MeshPrep.colorInBase}); the pack reads those from the
     * base stream. With it the small layouts keep block light 0..255 (sky light stays 8..248).
     */
    static boolean PACK_DEDUP = true;
    /** Sections the self-check samples (0 turns it off). */
    static final int SAMPLE = 64;

    /** Vertices uploaded per layout: index 0 = 16, 1 = 20, 2 = 24 fixed point, 3 = 28, 4 = 32, 5 = 24 float positions. Render thread. */
    static final long[] UPLOADED = new long[6];
    /** Uploaded sections and vertices whose positions were rounded (not on the 1/1024 grid). Render thread. */
    static long roundedSections;
    static long roundedVertices;
    /** Uploaded sections and vertices kept at 28 bytes because their positions were off the grid (exact mode). */
    static long widenedSections;
    static long widenedVertices;
    /** Uploaded sections and vertices with positions off the grid kept as floats at 24 bytes (exact mode). */
    static long offGridSections;
    static long offGridVertices;

    private CompactVertex() {
    }

    /**
     * Sections off the 1/1024 grid keep float positions while a shader host decodes compact
     * pack vertices ({@link Terrain#packCompactHost}), whose programs must read bit identical positions.
     */
    static boolean exact() {
        return EXACT || packCompactHost();
    }

    /** See {@link Terrain#packCompactHost}. */
    static boolean packCompactHost() {
        var h = ee.vance.antimatter.api.ShaderBridge.host();
        return h != null && h.decodesPackedTerrain();
    }

    private static final java.util.regex.Pattern UV0_INPUT = java.util.regex.Pattern.compile("\\b(in|attribute)\\b[^;]*\\bUV0\\b");

    /**
     * The source declares Position exactly as {@code in vec3 Position;} and UV0 as {@code in vec2 UV0;}, the two lines
     * the fixed point decode replaces ({@code TerrainShaders.instance}). A host's program may also not read UV0 at all
     * (a shadow program without texture), which needs no UV0 decode.
     */
    /**
     * The vertex source reading the fixed point layouts: Position as four shorts divided by the power of two in w
     * (1024 for the small layouts, whose w holds light and is above 1024), UV0 times 2^-16 in the small layouts. A float
     * position (three components) reads w = 1, so the same program draws the float layouts exactly. The 24 byte float
     * position layout ({@code MeshPrep.compactOffGrid}) reads four floats whose w, its tagged light word, is at least
     * 2^31: divided by 1 (exact), UV0 times 2^-16 like the small layouts.
     */
    static String fixedSource(String vsh) {
        return vsh.replace("in vec3 Position;",
                "in vec4 Position;\nbool amSmall() {return abs(Position.w) > 1024.0;}\n"
                + "float amDivisor() {return Position.w > 65536.0 ? 1.0 : amSmall() ? 1024.0 : Position.w;}\n"
                + "#define Position (Position.xyz / amDivisor())\n")
                .replace("in vec2 UV0;", "in vec2 UV0;\n#define UV0 (UV0 * (amSmall() ? 1.0 / 65536.0 : 1.0))\n");
    }

    static boolean fixedDecodable(String vsh, boolean hostProgram) {
        if (!vsh.contains("in vec3 Position;")) return false;
        if (vsh.contains("in vec2 UV0;")) return true;
        return hostProgram && !UV0_INPUT.matcher(vsh).find();
    }

    // ---------------------------------------------------------------- pack stream

    /** Vertices uploaded with a pack stream, their base and pack stream bytes, and those in the full fallback record. */
    static long packVertices;
    static long packBaseBytes;
    static long packSideBytes;
    static long packSideFull;
    /** The same uploads as the full layouts would have made them (32 byte pack stream, float base). */
    static long packFullBytes;
    /** Pack dedup: vertices whose pack reads UV2, or the colour, from the base stream; vertices that read a colour at all. */
    static long packUv2Base;
    static long packColorBase;
    static long packColorRead;
    /** The pack stream bytes these uploads would have taken without pack dedup. */
    static long packPlainBytes;

    static void packUploaded(MeshPrep.Info info, int vertices, int baseStride, int legacyBase) {
        ExtVertex.Layout l = info.sideLayout;
        if (l == null) return;
        packVertices += vertices;
        packBaseBytes += (long) vertices * baseStride;
        packSideBytes += (long) vertices * l.stride;
        packPlainBytes += (long) vertices * l.plain.stride;
        packFullBytes += (long) vertices * (legacyBase + ExtVertex.STRIDE);
        if (l.full()) packSideFull += vertices;
        if (l.uv2Base) packUv2Base += vertices;
        if (l.colorBase) packColorBase += vertices;
        if (l.readsColor()) packColorRead += vertices;
    }

    private static final Object SIDE_CHECK = new Object();
    private static int sideChecked;
    private static long sideCheckedVertices;
    private static long sideMismatches;
    private static long sideDedupVertices;
    private static String sideFirst;
    private static boolean sideReported;

    /** {@link #convertSide(long, int, ExtVertex.Layout, long, MeshPrep.Info)} for a layout that reads nothing from the base stream. */
    static long convertSide(long full, int vertices, ExtVertex.Layout to) {
        return convertSide(full, vertices, to, 0, null);
    }

    /**
     * {@link ExtVertex#convert} with the one-time self-check: for the first {@link #SAMPLE} sections every attribute a
     * pack program can read from the converted records is decoded the way the vertex fetch and the program decode it
     * and compared, bit for bit, with the full records. A layout reading UV2 or the colour from the base stream (pack
     * dedup) is checked against the section's base vertices as {@code info} encodes them from the BLOCK vertices at
     * {@code block} (encoded into scratch memory here, decoded the way location 3 and the colour binding read them).
     */
    static long convertSide(long full, int vertices, ExtVertex.Layout to, long block, MeshPrep.Info info) {
        if (to == ExtVertex.FULL || sideChecked >= SAMPLE || vertices <= 0) return ExtVertex.convert(full, vertices, to);
        boolean dedup = to.uv2Base || to.colorBase;
        if (dedup && (block == 0 || info == null)) throw new IllegalArgumentException(to + " needs the base vertices");
        long copy = MemoryUtil.nmemAlloc((long) ExtVertex.STRIDE * vertices);
        if (copy == 0) return ExtVertex.convert(full, vertices, to);
        long blockCopy = 0, base = 0;
        try {
            MemoryUtil.memCopy(full, copy, (long) ExtVertex.STRIDE * vertices);
            if (dedup) {
                blockCopy = MemoryUtil.nmemAlloc(32L * vertices);
                base = blockCopy == 0 ? 0 : MemoryUtil.nmemAlloc(32L * vertices);
                if (base == 0) return ExtVertex.convert(full, vertices, to);
                MemoryUtil.memCopy(block, blockCopy, 32L * vertices);
                info.encodeOnly(blockCopy, base, vertices, info.slot);
            }
            long out = ExtVertex.convert(full, vertices, to);
            Result r = dedup ? compareSide(copy, out, vertices, to, base, info.stride(), info.offGrid)
                    : compareSide(copy, out, vertices, to);
            recordSide(r, vertices, to);
            return out;
        } finally {
            MemoryUtil.nmemFree(copy);
            if (blockCopy != 0) MemoryUtil.nmemFree(blockCopy);
            if (base != 0) MemoryUtil.nmemFree(base);
        }
    }

    /** Decodes {@code vertices} records of layout {@code l} at {@code enc} and compares them with the full records at {@code full}. */
    static Result compareSide(long full, long enc, int vertices, ExtVertex.Layout l) {
        return compareSide(full, enc, vertices, l, 0, 0, false);
    }

    /**
     * {@link #compareSide(long, long, int, ExtVertex.Layout)} where the layout may read UV2 or the colour from the base
     * stream: {@code base} holds the section's compact base vertices ({@code baseStride} bytes, {@code offGrid}: the 24
     * byte float position layout).
     */
    static Result compareSide(long full, long enc, int vertices, ExtVertex.Layout l, long base, int baseStride, boolean offGrid) {
        Result r = new Result();
        for (int i = 0; i < vertices; i++) {
            int[] want = ExtVertex.decode(full + (long) ExtVertex.STRIDE * i, ExtVertex.FULL);
            int[] seen = l.uv2Base || l.colorBase ? MeshPrep.baseSeen(base + (long) baseStride * i, baseStride, offGrid) : null;
            int[] got = ExtVertex.decode(enc + (long) l.stride * i, l, seen);
            boolean same = true;
            for (int k = 0; k < want.length; k++) {
                // left out of the layout (NaN marker): the pack's programs never declare it
                if (got[k] == Float.floatToRawIntBits(Float.NaN) && k >= 5) continue;
                if (got[k] != want[k]) {
                    same = false;
                    String what = k < 2 ? "UV2 " + (k == 0 ? "x" : "y") + ": " + want[k] + " read as " + got[k]
                            : "pack attribute word " + k + ": " + Float.intBitsToFloat(want[k]) + " decoded as " + Float.intBitsToFloat(got[k]);
                    hard(r, i, what);
                    break;
                }
            }
            if (same) r.exact++;
        }
        return r;
    }

    private static void recordSide(Result r, int vertices, ExtVertex.Layout l) {
        String report = null;
        synchronized (SIDE_CHECK) {
            if (sideChecked >= SAMPLE) return;
            sideChecked++;
            sideCheckedVertices += vertices;
            if (l.uv2Base || l.colorBase) sideDedupVertices += vertices;
            sideMismatches += r.hard;
            if (sideFirst == null && r.first != null) sideFirst = l + ", " + r.first;
            if (sideChecked == SAMPLE && !sideReported) {
                sideReported = true;
                report = sideCheckLine();
            }
        }
        if (report != null) {
            if (sideMismatches > 0) Log.warn("Terrain: pack vertex self-check FAILED: " + report);
            else Log.info("Terrain: pack vertex self-check: " + report);
        }
    }

    static String sideCheckLine() {
        synchronized (SIDE_CHECK) {
            if (sideChecked == 0) return "not run";
            return String.format(Locale.ROOT, "%d sections, %d vertices (%d reading the base stream), %d mismatches%s", sideChecked,
                    sideCheckedVertices, sideDedupVertices, sideMismatches, sideFirst == null ? "" : " (first: " + sideFirst + ")");
        }
    }

    static String packLine() {
        if (packVertices == 0) return "Pack vertices: none uploaded with a pack stream";
        return String.format(Locale.ROOT,
                "Pack vertices (%s%s): %d uploaded, %.2f B base + %.2f B pack stream per vertex (%.2f B without dedup, full layouts %.2f B), %d in the full fallback record, "
                        + "UV2 from the base stream for %.1f%%, colour from the base stream for %.1f%% of those reading it; self-check %s",
                packCompactHost() ? "compact" : ShaderBridgeState.reason(), PACK_DEDUP ? ", dedup" : ", dedup off by antimatter.packDedup",
                packVertices, (double) packBaseBytes / packVertices, (double) packSideBytes / packVertices,
                (double) packPlainBytes / packVertices, (double) packFullBytes / packVertices, packSideFull,
                100.0 * packUv2Base / packVertices, packColorRead == 0 ? 0.0 : 100.0 * packColorBase / packColorRead, sideCheckLine());
    }

    /** Why the pack vertices are not compact (log only). */
    private static final class ShaderBridgeState {
        static String reason() {
            var h = ee.vance.antimatter.api.ShaderBridge.host();
            return h == null ? "no shader host" : "the shader host does not decode them";
        }
    }

    // ---------------------------------------------------------------- exactness

    /** The power of two the 24 byte layout divides a vertex's position by (MeshPrep.compact picks the same one). */
    static int scale(float fx, float fy, float fz) {
        int scale = 1024;
        while (scale > 1 && (Math.abs(fx) * scale > 32767 || Math.abs(fy) * scale > 32767
                || Math.abs(fz) * scale > 32767)) scale >>= 1;
        return scale;
    }

    /** One coordinate times its power of two scale is an integer in the signed 16 bit range: it decodes bit exactly. */
    static boolean onGrid(float f, int scale) {
        float s = f * scale; // a power of two: exact unless it leaves the float range
        return s == Math.rint(s) && Math.abs(s) <= 32767;
    }

    /**
     * Every position of {@code count} BLOCK vertices at {@code a} decodes to the same float from the fixed point layouts
     * ({@code small}: the 16 and 20 byte layouts, always 1/1024; else the 24 byte layout's per vertex scale).
     * Negative zero decodes as zero, which adds to the section offset identically.
     */
    static boolean exactPositions(long a, int count, boolean small) {
        for (long p = a, end = a + 32L * count; p < end; p += 32) {
            float x = MemoryUtil.memGetFloat(p), y = MemoryUtil.memGetFloat(p + 4), z = MemoryUtil.memGetFloat(p + 8);
            int scale = small ? 1024 : scale(x, y, z);
            if (!onGrid(x, scale) || !onGrid(y, scale) || !onGrid(z, scale)) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- counters

    static void uploaded(MeshPrep.Info info, int vertices) {
        int stride = info.stride();
        int at = info.offGrid ? 5 : stride == 16 ? 0 : stride == 20 ? 1 : stride == 24 ? 2 : stride == 28 ? 3 : 4;
        UPLOADED[at] += vertices;
        if (info.offGrid) {
            offGridSections++;
            offGridVertices += vertices;
        }
        if (info.rounded) {
            roundedSections++;
            roundedVertices += vertices;
        }
        if (info.wide) {
            widenedSections++;
            widenedVertices += vertices;
        }
    }

    static long compactVertices() {
        return UPLOADED[0] + UPLOADED[1] + UPLOADED[2] + UPLOADED[3] + UPLOADED[5];
    }

    static long savedBytes() {
        return UPLOADED[0] * 16 + UPLOADED[1] * 12 + (UPLOADED[2] + UPLOADED[5]) * 8 + UPLOADED[3] * 4;
    }

    static String line() {
        long all = compactVertices() + UPLOADED[4];
        return String.format(Locale.ROOT,
                "Compact vertices (%s%s%s): uploaded %d at 16 B, %d at 20 B, %d at 24 B, %d at 24 B float, %d at 28 B, %d at 32 B (%.1f%% compact, %.1f MB saved, %.2f B per vertex); "
                        + "%d vertices in %d sections with rounded positions, %d in %d sections kept at 24 B and %d in %d at 28 B for exact positions; self-check %s",
                "on", EXACT ? ", exact positions" : "",
                OFF_GRID ? "" : ", off grid compact off by antimatter.offgridCompact",
                UPLOADED[0], UPLOADED[1], UPLOADED[2], UPLOADED[5], UPLOADED[3], UPLOADED[4],
                all == 0 ? 0.0 : 100.0 * compactVertices() / all, savedBytes() / 1048576.0,
                all == 0 ? 0.0 : (double) (32 * all - savedBytes()) / all,
                roundedVertices, roundedSections, offGridVertices, offGridSections, widenedVertices, widenedSections, checkLine());
    }

    // ---------------------------------------------------------------- self-check

    private static final Object CHECK = new Object();
    private static int checked;
    private static long checkedVertices;
    private static long posExact;
    private static long posRounded;
    private static double posMaxError;
    private static long hardMismatches;
    private static String firstMismatch;
    private static boolean reported;

    /** The next prepared section is sampled (cheap racy read; the count is settled under the lock). */
    static boolean wantSample() {
        return checked < SAMPLE;
    }

    /**
     * Encodes {@code count} BLOCK vertices from {@code source} to {@code target} through {@code info} and compares the
     * decoded attributes with the originals. Same result as {@code info.encode}; also when {@code source == target}.
     */
    static void encodeChecked(MeshPrep.Info info, long source, long target, int count, int slot) {
        int stride = info.stride();
        long copy = MemoryUtil.nmemAlloc(32L * count);
        long enc = copy == 0 ? 0 : MemoryUtil.nmemAlloc((long) stride * count);
        if (enc == 0) {
            if (copy != 0) MemoryUtil.nmemFree(copy);
            info.encodeOnly(source, target, count, slot);
            return;
        }
        try {
            // The target can be a write-only mapping (the staging ring), which must never be read back:
            // encode into scratch memory, compare there, then copy the result over.
            MemoryUtil.memCopy(source, copy, 32L * count);
            info.encodeOnly(copy, enc, count, slot);
            Result r = compare(copy, enc, count, stride, slot, info.offGrid);
            MemoryUtil.memCopy(enc, target, (long) stride * count);
            record(r, count);
        } finally {
            MemoryUtil.nmemFree(enc);
            MemoryUtil.nmemFree(copy);
        }
    }

    /** What the vertex shader decodes from one compact layout, against the BLOCK original. */
    static final class Result {
        long exact;
        long rounded;
        double maxError;
        long hard;
        String first;
    }

    /**
     * Decodes {@code count} vertices of {@code stride} bytes at {@code enc} the way the vertex shader does (fixed point
     * divided by its power of two, atlas coordinates times 2^-16, light through the light map clamp) and compares them
     * with the BLOCK vertices at {@code orig}. Rounded positions are counted apart; any other difference is hard.
     */
    static Result compare(long orig, long enc, int count, int stride, int slot) {
        return compare(orig, enc, count, stride, slot, false);
    }

    /** {@code offGrid}: the 24 bytes are the float position layout ({@code MeshPrep.compactOffGrid}), not fixed point. */
    static Result compare(long orig, long enc, int count, int stride, int slot, boolean offGrid) {
        Result r = new Result();
        for (int i = 0; i < count; i++) {
            long o = orig + 32L * i, e = enc + (long) stride * i;
            float[] pos = new float[3];
            int rgba, ls, lt, sl;
            float u, v;
            if (stride == 16 || stride == 20) {
                for (int k = 0; k < 3; k++) pos[k] = MemoryUtil.memGetShort(e + 2L * k) / 1024f;
                lt = MemoryUtil.memGetByte(e + 6) & 255;
                ls = MemoryUtil.memGetByte(e + 7) & 255;
                rgba = MemoryUtil.memGetInt(e + 8) & 0xffffff | 0xff000000; // a missing alpha component reads as 1.0
                sl = MemoryUtil.memGetByte(e + 11) & 255;
                if (stride == 16) {
                    u = (MemoryUtil.memGetShort(e + 12) & 65535) * (1f / 65536f);
                    v = (MemoryUtil.memGetShort(e + 14) & 65535) * (1f / 65536f);
                } else {
                    u = MemoryUtil.memGetFloat(e + 12) * (1f / 65536f);
                    v = MemoryUtil.memGetFloat(e + 16) * (1f / 65536f);
                }
            } else if (stride == 24 && offGrid) {
                // the shader's w: the light word as a float, which must divide by 1 and scale UV0 (above 65536)
                float w = MemoryUtil.memGetFloat(e + MeshPrep.OFF_GRID_LIGHT);
                if (!(w > 65536f) || !Float.isFinite(w)) {
                    hard(r, i, "light word reads as w " + w);
                    continue;
                }
                for (int k = 0; k < 3; k++) pos[k] = MemoryUtil.memGetFloat(e + 4L * k) / 1f;
                lt = MemoryUtil.memGetByte(e + MeshPrep.OFF_GRID_LIGHT) & 255;
                ls = MemoryUtil.memGetByte(e + MeshPrep.OFF_GRID_LIGHT + 1) & 255;
                sl = MemoryUtil.memGetByte(e + MeshPrep.OFF_GRID_SLOT) & 255;
                rgba = MemoryUtil.memGetInt(e + MeshPrep.OFF_GRID_COLOR);
                u = (MemoryUtil.memGetShort(e + MeshPrep.OFF_GRID_UV) & 65535) * (1f / 65536f);
                v = (MemoryUtil.memGetShort(e + MeshPrep.OFF_GRID_UV + 2) & 65535) * (1f / 65536f);
            } else if (stride == 24) {
                int scale = MemoryUtil.memGetShort(e + 6);
                if (scale < 1 || scale > 1024 || Integer.bitCount(scale) != 1) {
                    hard(r, i, "position divisor " + scale);
                    continue;
                }
                float w = scale;
                for (int k = 0; k < 3; k++) pos[k] = MemoryUtil.memGetShort(e + 2L * k) / w;
                rgba = MemoryUtil.memGetInt(e + 8);
                u = MemoryUtil.memGetFloat(e + 12);
                v = MemoryUtil.memGetFloat(e + 16);
                lt = MemoryUtil.memGetByte(e + 20) & 255;
                ls = MemoryUtil.memGetByte(e + 21) & 255;
                sl = MemoryUtil.memGetByte(e + 22) & 255;
            } else if (stride == 28) {
                for (int k = 0; k < 3; k++) pos[k] = MemoryUtil.memGetFloat(e + 4L * k);
                rgba = MemoryUtil.memGetInt(e + 12);
                u = MemoryUtil.memGetFloat(e + 16);
                v = MemoryUtil.memGetFloat(e + 20);
                lt = MemoryUtil.memGetByte(e + 24) & 255;
                ls = MemoryUtil.memGetByte(e + 25) & 255;
                sl = MemoryUtil.memGetByte(e + 26) & 255;
            } else {
                hard(r, i, "stride " + stride);
                continue;
            }
            // half a step of the layout's fixed point grid; float positions (28 bytes) never round
            double halfStep = offGrid || stride == 28 ? 0 : stride == 24 ? 0.5 / MemoryUtil.memGetShort(e + 6) : 0.5 / 1024;
            boolean posSame = true;
            for (int k = 0; k < 3; k++) {
                float want = MemoryUtil.memGetFloat(o + 4L * k);
                if (pos[k] != want) { // == treats -0 and 0 alike: both add to the section offset identically
                    posSame = false;
                    double err = Math.abs((double) pos[k] - want);
                    if (!(err <= halfStep)) hard(r, i, "position " + want + " decoded as " + pos[k]);
                    r.maxError = Math.max(r.maxError, err);
                }
            }
            if (posSame) r.exact++;
            else r.rounded++;
            if (rgba != MemoryUtil.memGetInt(o + 12)) hard(r, i, "colour");
            if (Float.floatToRawIntBits(u) != MemoryUtil.memGetInt(o + 16)
                    || Float.floatToRawIntBits(v) != MemoryUtil.memGetInt(o + 20)) {
                hard(r, i, "uv " + MemoryUtil.memGetFloat(o + 16) + "," + MemoryUtil.memGetFloat(o + 20) + " decoded as " + u + "," + v);
            }
            if (lightSeen(lt) != lightSeen(MemoryUtil.memGetShort(o + 24))
                    || lightSeen(ls) != lightSeen(MemoryUtil.memGetShort(o + 26))) hard(r, i, "light");
            if (sl != (slot & 255)) hard(r, i, "slot");
        }
        return r;
    }

    /** The light map coordinate vanilla's lookup sees: uv / 256 clamped to [0.5 / 16, 15.5 / 16], in 1/256 units. */
    static int lightSeen(int uv) {
        return Math.clamp(uv, 8, 248);
    }

    private static void hard(Result r, int vertex, String what) {
        r.hard++;
        if (r.first == null) r.first = "vertex " + vertex + ": " + what;
    }

    private static void record(Result r, int count) {
        String report = null;
        synchronized (CHECK) {
            if (checked >= SAMPLE) return;
            checked++;
            checkedVertices += count;
            posExact += r.exact;
            posRounded += r.rounded;
            posMaxError = Math.max(posMaxError, r.maxError);
            hardMismatches += r.hard;
            if (firstMismatch == null) firstMismatch = r.first;
            if (checked == SAMPLE && !reported) {
                reported = true;
                report = checkLine();
            }
        }
        if (report != null) {
            if (hardMismatches > 0) Log.warn("Terrain: compact vertex self-check FAILED: " + report);
            else Log.info("Terrain: compact vertex self-check: " + report);
        }
    }

    static String checkLine() {
        synchronized (CHECK) {
            if (checked == 0) return "not run";
            return String.format(Locale.ROOT, "%d sections, %d vertices: %d positions exact, %d rounded (max error %.3g blocks), %d other mismatches%s",
                    checked, checkedVertices, posExact, posRounded, posMaxError, hardMismatches,
                    firstMismatch == null ? "" : " (first: " + firstMismatch + ")");
        }
    }

    /** Tests: the self-check starts over. */
    static void resetForTest() {
        synchronized (SIDE_CHECK) {
            sideChecked = 0;
            sideCheckedVertices = sideMismatches = sideDedupVertices = 0;
            sideFirst = null;
            sideReported = false;
        }
        synchronized (CHECK) {
            checked = 0;
            checkedVertices = posExact = posRounded = hardMismatches = 0;
            posMaxError = 0;
            firstMismatch = null;
            reported = false;
        }
    }
}
