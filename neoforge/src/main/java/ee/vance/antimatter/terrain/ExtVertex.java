package ee.vance.antimatter.terrain;

import org.lwjgl.system.MemoryUtil;

/**
 * The pack stream of a selected shader pack: per vertex a second {@link #STRIDE} byte record in its own buffer (the
 * page's side buffer, {@link Arena#side}), bound only while the pack draws. Vanilla's vertex in the base stream stays
 * exactly what it is without a pack (compact 28 bytes, or vanilla's 32), so shaders off fetch nothing more. Record
 * (published shaders.txt "Attributes", ShaderDoc "Vertex Format Extensions", shaders.properties oldLighting and
 * separateAo):
 * <pre>
 *   0  short2  UV2            vanilla's light coordinates exactly (the compact base clamps them to bytes)
 *   4  byte3   Normal         vanilla's normal (of a fluid the face's own), then one zero byte
 *   8  ushort mc_Entity.x+1  block id from the pack's block.properties plus one, 0 for none (ids reach 60000)
 *  10  ushort mc_Entity.y+2  render type plus two: 3 for fluid quads (type 1), 2 for block quads (type 0, as on Iris); 0 never
 *                            (a draw without these attributes reads 0 there: the shader falls back to vanilla's data)
 *  12  float  mc_midTexCoord the mean UV of the quad's four corners (exact floats)
 *  20  byte4  at_tangent     xyz tangent from the quad's first triangle, w handedness (+1 or -1), normalized
 *  24  byte3  at_midBlock    offset from the vertex to its block's centre in 1/64 block
 *  27  byte   at_midBlock.w  the block's light emission (0 to 15), plus 16 for a quad of a block the pack draws in another
 *                            layer (block.properties layer.*), plus 32 for its copy in that layer: the copy's base
 *                            vertex holds the block centre for all four corners (no area with vanilla's shaders), its
 *                            real corners are the centre minus at_midBlock / 64
 *  28  ubyte4 pack colour    rgb without face shade and smooth lighting, a the smooth lighting alone (normalized)
 * </pre>
 * Bytes 8 to 31 are the earlier extended vertex's 24 (offsets minus 24), in the same order. While the pack draws,
 * locations 3 (UV2) and 4 (Normal) come from here instead of the base stream. Pack dedup layouts ({@link Layout#dedup})
 * leave out UV2 or the colour of a section whose base stream holds them bit for bit, and the pack reads them there. The mesher records which block wrote each
 * quad and each vertex's colour ({@link ee.vance.antimatter.mesher.ExtRecorder}); quads nobody recorded (other mods'
 * extra section geometry) get no id, no offset, and vanilla's colour.
 */
public final class ExtVertex {
    private ExtVertex() {
    }

    /**
     * The extended attributes as the store binds them: location, byte offset in the vertex, components, GL type,
     * normalized (1) or not. Read as floats; ids and offsets are exact small integers.
     */
    static final int[][] ATTRIBUTES = {
            // id + 1 and render type + 2 as unsigned shorts (ids reach 60000, none is -1); render type 0: no data
            {ee.vance.antimatter.api.ShaderBridge.EXT_ENTITY, 8, 2, 0x1403 /* GL_UNSIGNED_SHORT */, 0},
            {ee.vance.antimatter.api.ShaderBridge.EXT_MID_TEX, 12, 2, 0x1406 /* GL_FLOAT */, 0},
            {ee.vance.antimatter.api.ShaderBridge.EXT_TANGENT, 20, 4, 0x1400 /* GL_BYTE */, 1},
            {ee.vance.antimatter.api.ShaderBridge.EXT_MID_BLOCK, 24, 4, 0x1400 /* GL_BYTE */, 0},
            {ee.vance.antimatter.api.ShaderBridge.EXT_COLOR, 28, 4, 0x1401 /* GL_UNSIGNED_BYTE */, 1},
    };
    /** Bytes per vertex of the pack stream. */
    static final int STRIDE = 32;
    /** Byte offsets in the record of UV2 (location 3) and Normal (location 4). */
    static final int UV2 = 0;
    static final int NORMAL = 4;
    /** Byte offset of the pack colour in the full record. */
    static final int COLOR = 28;
    /** Start of the pack's own 24 bytes. */
    private static final int P = 8;

    /**
     * Where a page's pack stream keeps each attribute. {@link #FULL} is the record above (every attribute, float mean
     * UV). A packed layout ({@link #packed}) keeps UV2, Normal and mc_Entity in the same bytes and then only the
     * attributes the pack's programs declare, its mean UV as two unsigned shorts (u * 2^16, read as float and divided
     * by 2^16 in the program: exact for every value on that grid). {@link #FULL_SCALED} is the full record with the mean
     * UV times 2^16 (exact, a power of two), for sections whose mean UVs are off the 2^-16 grid, read by the same
     * program. The other attributes keep their bytes and GL types, so the values the pack reads are bit identical.
     */
    static final class Layout {
        /** Bytes per vertex. */
        final int stride;
        /** {@code ATTR_*} bits of the attributes kept; {@link ee.vance.antimatter.api.ShaderBridge#FULL} for the full record. */
        final int mask;
        /** The mean UV is stored times 2^16 (u16 in a packed layout, float in {@link #FULL_SCALED}). */
        final boolean scaledMid;
        /** {location, offset, components, GL type, normalized} of the EXT_* attributes kept. */
        final int[][] attributes;
        /** Offsets of UV2 (-1: read from the base stream, see {@link #uv2Base}), Normal and the full record's attribute bytes 8..31 (-1 = left out). */
        final int uv2, normal, entity, midTex, tangent, midBlock, color;
        /** The mean UV as two unsigned shorts (else two floats). */
        final boolean shortMid;
        /**
         * Pack dedup ({@link CompactVertex#PACK_DEDUP}): UV2 is not stored, the pack reads it from the base stream's light
         * bytes (location 3 as the base binds it), which hold it exactly for every vertex of the section
         * ({@link MeshPrep#lightInBase}).
         */
        final boolean uv2Base;
        /**
         * Pack dedup: the pack's colour is not stored, the pack reads it from the base stream's colour bytes, which equal it
         * for every vertex of the section ({@link MeshPrep#colorInBase}).
         */
        final boolean colorBase;
        /** The same attributes with UV2 and colour stored (this layout itself when it stores both). */
        final Layout plain;

        private Layout(int mask, boolean scaledMid, boolean shortMid) {
            this(mask, scaledMid, shortMid, false, false, null);
        }

        private Layout(int mask, boolean scaledMid, boolean shortMid, boolean uv2Base, boolean colorBase, Layout plain) {
            this.mask = mask;
            this.scaledMid = scaledMid;
            this.shortMid = shortMid;
            this.uv2Base = uv2Base;
            this.plain = plain == null ? this : plain;
            boolean full = mask == ee.vance.antimatter.api.ShaderBridge.FULL;
            java.util.ArrayList<int[]> at = new java.util.ArrayList<>();
            int o = 0;
            if (uv2Base) uv2 = -1;
            else {
                uv2 = o;
                o += 4;
            }
            normal = o; // three signed bytes and the pad byte
            o += 4;
            entity = o;
            at.add(new int[]{ee.vance.antimatter.api.ShaderBridge.EXT_ENTITY, o, 2, 0x1403, 0});
            o += 4;
            if (full || (mask & ee.vance.antimatter.api.ShaderBridge.ATTR_MID_TEX) != 0) {
                midTex = o;
                at.add(new int[]{ee.vance.antimatter.api.ShaderBridge.EXT_MID_TEX, o, 2, shortMid ? 0x1403 : 0x1406, 0});
                o += shortMid ? 4 : 8;
            } else midTex = -1;
            if (full || (mask & ee.vance.antimatter.api.ShaderBridge.ATTR_TANGENT) != 0) {
                tangent = o;
                at.add(new int[]{ee.vance.antimatter.api.ShaderBridge.EXT_TANGENT, o, 4, 0x1400, 1});
                o += 4;
            } else tangent = -1;
            if (full || (mask & ee.vance.antimatter.api.ShaderBridge.ATTR_MID_BLOCK) != 0) {
                midBlock = o;
                at.add(new int[]{ee.vance.antimatter.api.ShaderBridge.EXT_MID_BLOCK, o, 4, 0x1400, 0});
                o += 4;
            } else midBlock = -1;
            boolean hasColor = full || (mask & ee.vance.antimatter.api.ShaderBridge.ATTR_COLOR) != 0;
            this.colorBase = colorBase && hasColor;
            if (hasColor && !this.colorBase) {
                color = o;
                at.add(new int[]{ee.vance.antimatter.api.ShaderBridge.EXT_COLOR, o, 4, 0x1401, 1});
                o += 4;
            } else color = -1;
            stride = o;
            attributes = at.toArray(new int[0][]);
        }

        boolean full() {
            return !shortMid && midTex == P + 4 && stride == STRIDE;
        }

        /** The pack reads the colour attribute at all (stored, or from the base stream). */
        boolean readsColor() {
            return color >= 0 || colorBase;
        }

        /**
         * This packed layout with UV2 ({@code uv2Base}) and the colour ({@code colorBase}, only where it keeps one) read
         * from the base stream instead of stored. The full layouts never change.
         */
        Layout dedup(boolean uv2Base, boolean colorBase) {
            Layout p = plain;
            if (p.full() || !p.shortMid) return p;
            colorBase &= p.color >= 0;
            int i = (uv2Base ? 1 : 0) | (colorBase ? 2 : 0);
            return i == 0 ? p : DEDUP[p.mask & 15][i];
        }

        @Override
        public String toString() {
            return stride + " B" + (full() ? scaledMid ? " (full, mean UV scaled)" : " (full)" : " (packed")
                    + (uv2Base ? ", UV2 from base" : "") + (colorBase ? ", colour from base" : "") + (full() ? "" : ")");
        }
    }

    /** The full record: every attribute, float mean UV (pack hosts that do not decode packed vertices). */
    static final Layout FULL = new Layout(ee.vance.antimatter.api.ShaderBridge.FULL, false, false);
    /** The full record with the mean UV times 2^16: the fallback of a packed layout. */
    static final Layout FULL_SCALED = new Layout(ee.vance.antimatter.api.ShaderBridge.FULL, true, false);
    private static final Layout[] PACKED = new Layout[16];
    /** Per mask: index 1 UV2 from base, 2 colour from base, 3 both (0 unused: {@link #PACKED}). */
    private static final Layout[][] DEDUP = new Layout[16][4];

    static {
        for (int m = 0; m < 16; m++) {
            PACKED[m] = new Layout(m, true, true);
            for (int i = 1; i < 4; i++) {
                boolean col = (i & 2) != 0;
                DEDUP[m][i] = col && (m & ee.vance.antimatter.api.ShaderBridge.ATTR_COLOR) == 0 ? ((i & 1) == 0 ? PACKED[m] : DEDUP[m][1])
                        : new Layout(m, true, true, (i & 1) != 0, col, PACKED[m]);
            }
        }
    }

    /** The packed layout keeping the attributes of {@code mask} ({@code ATTR_*} bits). */
    static Layout packed(int mask) {
        return PACKED[mask & 15];
    }

    /**
     * The pack stream layout of one chunk layer ({@code ShaderBridge.LAYER_*} code, 0 for others) for a terrain vertex:
     * packed when the host decodes it and the store packs, else full.
     */
    static Layout layoutFor(ee.vance.antimatter.api.ShaderBridge.TerrainVertex tv, boolean packCompact, int layerCode) {
        return tv != null && packCompact && tv.packed() ? packed(tv.layerAttributes(layerCode)) : FULL;
    }

    /** {@link #layoutFor} of the union of all layers. */
    static Layout layoutFor(ee.vance.antimatter.api.ShaderBridge.TerrainVertex tv, boolean packCompact) {
        return layoutFor(tv, packCompact, 0);
    }

    /** Every mean UV of {@code vertices} full records at {@code a} is k / 2^16 with k in 0..65535 (not -0, not NaN). */
    static boolean midTexFitsShort(long a, int vertices) {
        for (long p = a + P + 4, end = a + (long) STRIDE * vertices; p < end; p += STRIDE) {
            if (!shortExact(MemoryUtil.memGetFloat(p)) || !shortExact(MemoryUtil.memGetFloat(p + 4))) return false;
        }
        return true;
    }

    static boolean shortExact(float f) {
        float s = f * 65536f; // a power of two: exact for every f in range
        return s >= 0f && s <= 65535f && s == (int) s && Float.floatToRawIntBits(f) != 0x80000000;
    }

    /**
     * The records of {@code vertices} full records at {@code full} (from {@link #widen}) in layout {@code to}: a packed
     * layout in new native memory (and {@code full} freed), or {@link #FULL_SCALED} in place (mean UV times 2^16).
     * Returns the address of the result. {@code to} must be packed with a mean UV only when
     * {@link #midTexFitsShort} holds.
     */
    static long convert(long full, int vertices, Layout to) {
        if (to == FULL) return full;
        if (to.full()) {
            for (long p = full + P + 4, end = full + (long) STRIDE * vertices; p < end; p += STRIDE) {
                MemoryUtil.memPutFloat(p, MemoryUtil.memGetFloat(p) * 65536f);
                MemoryUtil.memPutFloat(p + 4, MemoryUtil.memGetFloat(p + 4) * 65536f);
            }
            return full;
        }
        int s = to.stride;
        long out = MemoryUtil.nmemAlloc(Math.max(1L, (long) vertices * s));
        for (int i = 0; i < vertices; i++) {
            long src = full + (long) STRIDE * i, d = out + (long) s * i;
            if (to.uv2 >= 0) MemoryUtil.memPutLong(d + to.uv2, MemoryUtil.memGetLong(src)); // UV2, Normal and its pad byte
            else MemoryUtil.memPutInt(d + to.normal, MemoryUtil.memGetInt(src + NORMAL)); // Normal and its pad byte
            MemoryUtil.memPutInt(d + to.entity, MemoryUtil.memGetInt(src + P));
            if (to.midTex >= 0) {
                int u = (int) (MemoryUtil.memGetFloat(src + P + 4) * 65536f);
                int v = (int) (MemoryUtil.memGetFloat(src + P + 8) * 65536f);
                MemoryUtil.memPutInt(d + to.midTex, u & 0xFFFF | v << 16);
            }
            if (to.tangent >= 0) MemoryUtil.memPutInt(d + to.tangent, MemoryUtil.memGetInt(src + P + 12));
            if (to.midBlock >= 0) MemoryUtil.memPutInt(d + to.midBlock, MemoryUtil.memGetInt(src + P + 16));
            if (to.color >= 0) MemoryUtil.memPutInt(d + to.color, MemoryUtil.memGetInt(src + P + 20));
        }
        MemoryUtil.nmemFree(full);
        return out;
    }

    /**
     * What a pack program reads from one record, as the vertex fetch converts it and the program decodes it (attribute
     * float bits): UV2 x, y; Normal x, y, z; then x, y, z, w of mc_Entity, mean UV (times 2^-16 when scaled), at_tangent,
     * at_midBlock, colour. Attributes the layout leaves out read as {@link Float#NaN} (the program never declares them).
     * A layout that reads UV2 or the colour from the base stream needs {@link #decode(long, Layout, int[])}.
     */
    static int[] decode(long rec, Layout l) {
        if (l.uv2Base || l.colorBase) throw new IllegalArgumentException(l + " reads the base stream");
        return decode(rec, l, null);
    }

    /**
     * {@link #decode(long, Layout)} with what the base stream's vertex gives the pack ({@link MeshPrep#baseSeen}: block
     * light, sky light as location 3 reads them, and the colour's four normalized bytes as one word), used where the
     * layout takes UV2 or the colour from there.
     */
    static int[] decode(long rec, Layout l, int[] base) {
        int[] r = new int[5 + 20];
        if (l.uv2Base) {
            r[0] = base[0];
            r[1] = base[1];
        } else {
            r[0] = MemoryUtil.memGetShort(rec + l.uv2);
            r[1] = MemoryUtil.memGetShort(rec + l.uv2 + 2);
        }
        for (int k = 0; k < 3; k++) r[2 + k] = Float.floatToRawIntBits(snormByte(MemoryUtil.memGetByte(rec + l.normal + k)));
        java.util.Arrays.fill(r, 5, r.length, Float.floatToRawIntBits(Float.NaN));
        r[5] = Float.floatToRawIntBits(MemoryUtil.memGetShort(rec + l.entity) & 0xFFFF);
        r[6] = Float.floatToRawIntBits(MemoryUtil.memGetShort(rec + l.entity + 2) & 0xFFFF);
        r[7] = Float.floatToRawIntBits(0f);
        r[8] = Float.floatToRawIntBits(1f);
        if (l.midTex >= 0) {
            float u = l.shortMid ? MemoryUtil.memGetShort(rec + l.midTex) & 0xFFFF : MemoryUtil.memGetFloat(rec + l.midTex);
            float v = l.shortMid ? MemoryUtil.memGetShort(rec + l.midTex + 2) & 0xFFFF : MemoryUtil.memGetFloat(rec + l.midTex + 4);
            if (l.scaledMid) {
                u *= 1f / 65536f;
                v *= 1f / 65536f;
            }
            r[9] = Float.floatToRawIntBits(u);
            r[10] = Float.floatToRawIntBits(v);
            r[11] = Float.floatToRawIntBits(0f);
            r[12] = Float.floatToRawIntBits(1f);
        }
        if (l.tangent >= 0) {
            for (int k = 0; k < 4; k++) r[13 + k] = Float.floatToRawIntBits(snormByte(MemoryUtil.memGetByte(rec + l.tangent + k)));
        }
        if (l.midBlock >= 0) {
            for (int k = 0; k < 4; k++) r[17 + k] = Float.floatToRawIntBits(MemoryUtil.memGetByte(rec + l.midBlock + k));
        }
        if (l.color >= 0) {
            for (int k = 0; k < 4; k++) r[21 + k] = Float.floatToRawIntBits((MemoryUtil.memGetByte(rec + l.color + k) & 255) / 255f);
        } else if (l.colorBase) {
            for (int k = 0; k < 4; k++) r[21 + k] = Float.floatToRawIntBits((base[2] >>> 8 * k & 255) / 255f);
        }
        return r;
    }

    /** GL's signed normalized byte conversion: max(b / 127, -1). */
    private static float snormByte(byte b) {
        return Math.max(b / 127f, -1f);
    }

    /** Bytes of one component of a GL attribute type of {@link #ATTRIBUTES}. */
    static int typeBytes(int glType) {
        return switch (glType) {
            case 0x1400, 0x1401 -> 1;
            case 0x1402, 0x1403 -> 2;
            case 0x1404, 0x1405, 0x1406 -> 4;
            default -> throw new IllegalArgumentException("type " + glType);
        };
    }

    /** Per quad info words: pos = x | y << 4 | z << 8 | {@link #HAS_POS} (section-relative block), material below. */
    public static final int HAS_POS = 1 << 12;

    /** Material word: id + 1 (low 16 bits, 0 for none), fluid flag, light emission (bits 20 to 23), layer move (24, 25). */
    public static int material(int id, boolean fluid, int emission) {
        return material(id, fluid, emission, 0);
    }

    public static int material(int id, boolean fluid, int emission, int move) {
        int stored = id < 0 ? 0 : Math.min(id, 65534) + 1;
        return stored | (fluid ? 1 << 16 : 0) | (emission & 15) << 20 | (move & 3) << 24;
    }

    /** Layer moves: the quad of a block the pack draws in another layer, and its copy in that layer. */
    public static final int MOVED = 1, MOVED_COPY = 2;

    /**
     * The pack stream records of {@code vertices} BLOCK vertices at {@code a} (read before compact strips Normal and
     * clamps UV2), in new native memory (the caller frees it). {@code info}: 2 words per quad (pos, material), one
     * colour per vertex, then (only when the mesh has layer-move copies) one word per vertex: a copy's real corner as its
     * offset to the block centre in 1/64 block (bytes x, y, z, bit 24 set), 0 for any other vertex; or null. A copy's
     * own position already is the block centre (the mesher put it there).
     */
    static long widen(long a, int vertices, int[] quadInfo) {
        float[] CORNER = CORNERS.get();
        int stride = STRIDE;
        long out = MemoryUtil.nmemAlloc(Math.max(1L, (long) vertices * stride));
        int quads = vertices / 4;
        for (int q = 0; q < quads; q++) {
            long src = a + 128L * q;
            long dst = out + (long) stride * 4 * q;
            for (int k = 0; k < 4; k++) {
                base(src + 32L * k, dst + (long) stride * k);
            }
            int pos = 0;
            int mat = material(-1, false, 0);
            boolean known = false;
            if (quadInfo != null && 2 * q + 1 < quadInfo.length) {
                pos = quadInfo[2 * q];
                mat = quadInfo[2 * q + 1];
                known = (pos & HAS_POS) != 0;
            }
            short id = (short) (mat & 0xFFFF);
            short renderType = (short) (known && (mat & 1 << 16) != 0 ? 3 : 2); // stored plus two
            int move = known ? mat >>> 24 & 3 : 0;
            byte emission = (byte) ((mat >>> 20 & 15) | move << 4);

            float cx = (pos & 15) + 0.5f, cy = (pos >> 4 & 15) + 0.5f, cz = (pos >> 8 & 15) + 0.5f;
            // a layer-move copy has every corner on the block centre in its base vertex; its real corners were kept
            int offBase = quads * 2 + vertices + 4 * q;
            boolean copy = move == MOVED_COPY && quadInfo != null && offBase + 3 < quadInfo.length && (quadInfo[offBase] & 1 << 24) != 0;
            for (int k = 0; k < 4; k++) {
                if (copy) {
                    int o = quadInfo[offBase + k];
                    CORNER[3 * k] = cx - (byte) o / 64f;
                    CORNER[3 * k + 1] = cy - (byte) (o >> 8) / 64f;
                    CORNER[3 * k + 2] = cz - (byte) (o >> 16) / 64f;
                } else {
                    CORNER[3 * k] = MemoryUtil.memGetFloat(src + 32L * k);
                    CORNER[3 * k + 1] = MemoryUtil.memGetFloat(src + 32L * k + 4);
                    CORNER[3 * k + 2] = MemoryUtil.memGetFloat(src + 32L * k + 8);
                }
            }
            float x0 = CORNER[0], y0 = CORNER[1], z0 = CORNER[2];
            float x1 = CORNER[3], y1 = CORNER[4], z1 = CORNER[5];
            float x2 = CORNER[6], y2 = CORNER[7], z2 = CORNER[8];
            float x3 = CORNER[9], y3 = CORNER[10], z3 = CORNER[11];
            float u0 = MemoryUtil.memGetFloat(src + 16), v0 = MemoryUtil.memGetFloat(src + 20);
            float u1 = MemoryUtil.memGetFloat(src + 48), v1 = MemoryUtil.memGetFloat(src + 52);
            float u2 = MemoryUtil.memGetFloat(src + 80), v2 = MemoryUtil.memGetFloat(src + 84);
            float u3 = MemoryUtil.memGetFloat(src + 112), v3 = MemoryUtil.memGetFloat(src + 116);
            float midU = (u0 + u1 + u2 + u3) * 0.25f;
            float midV = (v0 + v1 + v2 + v3) * 0.25f;

            // surface normal: (v2 - v0) x (v3 - v1), normalized (left as is when zero)
            float ax = x2 - x0, ay = y2 - y0, az = z2 - z0;
            float bx = x3 - x1, by = y3 - y1, bz = z3 - z1;
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nl != 0f) {
                nx /= nl;
                ny /= nl;
                nz /= nl;
            }
            // The game writes "up" for every face of a fluid. Packs would mirror the sky and the land in the sides of
            // falling water as if they lay flat, so a fluid's faces get the way they really look (as Iris does it).
            if (known && nl != 0f && (mat & 1 << 16) != 0) {
                int real = (snorm(nx) & 255) | (snorm(ny) & 255) << 8 | (snorm(nz) & 255) << 16;
                for (int k = 0; k < 4; k++) {
                    MemoryUtil.memPutInt(dst + (long) stride * k + NORMAL, real);
                }
            }
            // tangent and bitangent of the first triangle (v0, v1, v2); f = 1 where the UV determinant is zero
            float e1x = x1 - x0, e1y = y1 - y0, e1z = z1 - z0;
            float e2x = x2 - x0, e2y = y2 - y0, e2z = z2 - z0;
            float du1 = u1 - u0, dv1 = v1 - v0, du2 = u2 - u0, dv2 = v2 - v0;
            float det = du1 * dv2 - du2 * dv1;
            float f = det == 0f ? 1f : 1f / det;
            float tx = f * (dv2 * e1x - dv1 * e2x);
            float ty = f * (dv2 * e1y - dv1 * e2y);
            float tz = f * (dv2 * e1z - dv1 * e2z);
            float sx = f * (-du2 * e1x + du1 * e2x);
            float sy = f * (-du2 * e1y + du1 * e2y);
            float sz = f * (-du2 * e1z + du1 * e2z);
            float tl = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (tl != 0f) {
                tx /= tl;
                ty /= tl;
                tz /= tl;
            }
            float sl = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
            if (sl != 0f) {
                sx /= sl;
                sy /= sl;
                sz /= sl;
            }
            // predicted bitangent: tangent x normal; the stored handedness makes it the actual one
            float px = ty * nz - tz * ny, py = tz * nx - tx * nz, pz = tx * ny - ty * nx;
            float w = sx * px + sy * py + sz * pz < 0f ? -1f : 1f;
            byte btx = snorm(tx), bty = snorm(ty), btz = snorm(tz), btw = snorm(w);

            for (int k = 0; k < 4; k++) {
                long d = dst + (long) stride * k;
                MemoryUtil.memPutShort(d + P, id);
                MemoryUtil.memPutShort(d + P + 2, renderType);
                MemoryUtil.memPutFloat(d + P + 4, midU);
                MemoryUtil.memPutFloat(d + P + 8, midV);
                MemoryUtil.memPutByte(d + P + 12, btx);
                MemoryUtil.memPutByte(d + P + 13, bty);
                MemoryUtil.memPutByte(d + P + 14, btz);
                MemoryUtil.memPutByte(d + P + 15, btw);
                if (known) {
                    MemoryUtil.memPutByte(d + P + 16, sbyte((cx - CORNER[3 * k]) * 64f));
                    MemoryUtil.memPutByte(d + P + 17, sbyte((cy - CORNER[3 * k + 1]) * 64f));
                    MemoryUtil.memPutByte(d + P + 18, sbyte((cz - CORNER[3 * k + 2]) * 64f));
                } else {
                    MemoryUtil.memPutShort(d + P + 16, (short) 0);
                    MemoryUtil.memPutByte(d + P + 18, (byte) 0);
                }
                MemoryUtil.memPutByte(d + P + 19, emission);
                int col = 0;
                int ci = quads * 2 + 4 * q + k;
                if (quadInfo != null && ci < quadInfo.length) {
                    col = quadInfo[ci];
                }
                if (col == 0) {
                    col = MemoryUtil.memGetInt(src + 32L * k + 12) | 0xFF000000; // vanilla's colour, no separate AO
                }
                MemoryUtil.memPutInt(d + P + 20, col);
            }
        }
        // a vertex count that is not a multiple of 4 (never for QUADS meshes): vanilla's part, no pack data
        for (int i = quads * 4; i < vertices; i++) {
            long d = out + (long) stride * i;
            MemoryUtil.memSet(d, 0, stride);
            base(a + 32L * i, d);
            MemoryUtil.memPutShort(d + P + 2, (short) 2);
            MemoryUtil.memPutInt(d + P + 20, MemoryUtil.memGetInt(a + 32L * i + 12) | 0xFF000000);
        }
        return out;
    }

    /** UV2 and Normal of the BLOCK vertex at {@code v} into the record at {@code d} (the pad byte after Normal zero). */
    private static void base(long v, long d) {
        MemoryUtil.memPutInt(d + UV2, MemoryUtil.memGetInt(v + 24));
        MemoryUtil.memPutInt(d + NORMAL, MemoryUtil.memGetInt(v + 28) & 0x00FFFFFF);
    }

    /** The four corners of the quad being widened (x, y, z each), per thread. */
    private static final ThreadLocal<float[]> CORNERS = ThreadLocal.withInitial(() -> new float[12]);

    private static byte snorm(float v) {
        return (byte) Math.round(Math.max(-1f, Math.min(1f, v)) * 127f);
    }

    private static byte sbyte(float v) {
        return (byte) Math.max(-128, Math.min(127, Math.round(v)));
    }
}
