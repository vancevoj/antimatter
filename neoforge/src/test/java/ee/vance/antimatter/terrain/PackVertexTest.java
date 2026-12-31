package ee.vance.antimatter.terrain;

import ee.vance.antimatter.api.ShaderBridge;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Compact pack vertices: the packed pack stream layouts, their conversion, decode and self-check, and the base decode gate. */
class PackVertexTest {
    private static final int SILDUR = ShaderBridge.ATTR_MID_TEX | ShaderBridge.ATTR_TANGENT | ShaderBridge.ATTR_COLOR;

    @AfterEach
    void restore() {
        CompactVertex.resetForTest();
    }

    private static void vertex(long p, float x, float y, float z, int abgr, float u, float v, int light, int normal) {
        MemoryUtil.memPutFloat(p, x);
        MemoryUtil.memPutFloat(p + 4, y);
        MemoryUtil.memPutFloat(p + 8, z);
        MemoryUtil.memPutInt(p + 12, abgr);
        MemoryUtil.memPutFloat(p + 16, u);
        MemoryUtil.memPutFloat(p + 20, v);
        MemoryUtil.memPutInt(p + 24, light);
        MemoryUtil.memPutInt(p + 28, normal | 7 << 24);
    }

    /** {@code quads} quads of BLOCK vertices on the block grid, with atlas UVs of 16 pixel sprites in a 1024 atlas. */
    private static long blockQuads(int quads, boolean offGridUv) {
        long a = MemoryUtil.nmemCalloc(quads * 4L, 32);
        for (int q = 0; q < quads; q++) {
            float x = q % 16, y = q / 16 % 16, z = 3;
            float u0 = (q * 16 % 1024) / 1024f, v0 = (q * 16 / 1024 * 16 % 1024) / 1024f;
            float u1 = u0 + 16 / 1024f, v1 = v0 + 16 / 1024f;
            if (offGridUv && q == quads / 2) {
                u1 = u0 + 0.3f / 1024f; // not on the 2^-16 grid: neither is the mean
            }
            int light = (q % 16 * 16) | (240 - q % 15 * 16) << 16;
            long p = a + 128L * q;
            vertex(p, x, y, z, 0xFF808080 | q, u0, v0, light, 0x007F00);
            vertex(p + 32, x, y + 1, z, 0xFF707070, u0, v1, light + 3, 0x007F00);
            vertex(p + 64, x + 1, y + 1, z, 0xFF606060, u1, v1, light, 0x007F00);
            vertex(p + 96, x + 1, y, z, 0xFF505050, u1, v0, light, 0x007F00);
        }
        return a;
    }

    private static int[] info(int quads) {
        int[] info = new int[quads * 2 + quads * 4];
        for (int q = 0; q < quads; q++) {
            info[2 * q] = (q % 16) | (q / 16 % 16) << 4 | 3 << 8 | ExtVertex.HAS_POS;
            info[2 * q + 1] = ExtVertex.material(10000 + q, q % 5 == 0, q % 16, 0);
            for (int k = 0; k < 4; k++) info[quads * 2 + 4 * q + k] = 0x40302010 + q * 4 + k;
        }
        return info;
    }

    @Test
    void packedLayoutsHoldOnlyWhatTheyKeepWithoutGapsOrOverlaps() {
        for (int mask = 0; mask < 16; mask++) {
            ExtVertex.Layout l = ExtVertex.packed(mask);
            assertTrue(l.scaledMid && l.shortMid && !l.full());
            assertEquals(0, l.stride % 4);
            boolean[] used = new boolean[l.stride];
            for (int b = 0; b < 8; b++) used[b] = true; // UV2, Normal and its pad byte
            int expect = 12;
            for (int[] at : l.attributes) {
                int bytes = at[2] * ExtVertex.typeBytes(at[3]);
                assertEquals(0, at[1] % 4, "mask " + mask + " location " + at[0]);
                for (int b = at[1]; b < at[1] + bytes; b++) {
                    assertFalse(used[b], "mask " + mask + " byte " + b);
                    used[b] = true;
                }
                if (at[0] != ShaderBridge.EXT_ENTITY) expect += 4;
            }
            for (boolean b : used) assertTrue(b, "mask " + mask + ": unused byte");
            assertEquals(expect, l.stride, "mask " + mask);
            assertEquals((mask & ShaderBridge.ATTR_MID_TEX) != 0, l.midTex >= 0);
            assertEquals((mask & ShaderBridge.ATTR_TANGENT) != 0, l.tangent >= 0);
            assertEquals((mask & ShaderBridge.ATTR_MID_BLOCK) != 0, l.midBlock >= 0);
            assertEquals((mask & ShaderBridge.ATTR_COLOR) != 0, l.color >= 0);
        }
        // Sildur's Vibrant: mc_Entity, mc_midTexCoord, at_tangent and the pack's colour
        assertEquals(24, ExtVertex.packed(SILDUR).stride);
        assertEquals(12, ExtVertex.packed(0).stride);
        assertEquals(32, ExtVertex.FULL.stride);
        assertEquals(32, ExtVertex.FULL_SCALED.stride);
        assertTrue(ExtVertex.FULL.full() && ExtVertex.FULL_SCALED.full());
        // the full layouts bind exactly the record's attributes, the mean UV as floats
        assertEquals(ExtVertex.ATTRIBUTES.length, ExtVertex.FULL.attributes.length);
        for (int i = 0; i < ExtVertex.ATTRIBUTES.length; i++) {
            assertEquals(java.util.Arrays.toString(ExtVertex.ATTRIBUTES[i]), java.util.Arrays.toString(ExtVertex.FULL.attributes[i]));
        }
    }

    @Test
    void layoutFollowsTheHostAndTheSwitch() {
        ShaderBridge.TerrainVertex legacy = new ShaderBridge.TerrainVertex(new int[0], null);
        ShaderBridge.TerrainVertex packed = new ShaderBridge.TerrainVertex(new int[0], null, SILDUR);
        assertFalse(legacy.packed());
        assertTrue(legacy.reads(ShaderBridge.ATTR_MID_BLOCK));
        assertTrue(packed.packed());
        assertFalse(packed.reads(ShaderBridge.ATTR_MID_BLOCK));
        assertSame(ExtVertex.FULL, ExtVertex.layoutFor(null, true));
        assertSame(ExtVertex.FULL, ExtVertex.layoutFor(legacy, true));
        assertSame(ExtVertex.FULL, ExtVertex.layoutFor(packed, false));
        assertSame(ExtVertex.packed(SILDUR), ExtVertex.layoutFor(packed, true));
    }

    @Test
    void perLayerAttributeSets() {
        int[] per = new int[5];
        per[ShaderBridge.LAYER_SOLID] = ShaderBridge.ATTR_MID_TEX | ShaderBridge.ATTR_COLOR;
        per[ShaderBridge.LAYER_CUTOUT_MIPPED] = ShaderBridge.ATTR_MID_TEX | ShaderBridge.ATTR_COLOR;
        per[ShaderBridge.LAYER_CUTOUT] = ShaderBridge.ATTR_MID_TEX | ShaderBridge.ATTR_COLOR;
        per[ShaderBridge.LAYER_TRANSLUCENT] = ShaderBridge.ATTR_TANGENT | ShaderBridge.ATTR_COLOR;
        int attrs = ShaderBridge.layered(per);
        ShaderBridge.TerrainVertex tv = new ShaderBridge.TerrainVertex(new int[0], null, attrs);
        assertTrue(tv.packed());
        assertEquals(SILDUR, attrs & 15); // the union serves any other layer
        for (int code = 1; code <= 4; code++) assertEquals(per[code], tv.layerAttributes(code), "layer " + code);
        assertEquals(SILDUR, tv.layerAttributes(0));
        assertEquals(SILDUR, tv.layerAttributes(5));
        assertEquals(20, ExtVertex.layoutFor(tv, true, ShaderBridge.LAYER_SOLID).stride);
        assertEquals(20, ExtVertex.layoutFor(tv, true, ShaderBridge.LAYER_TRANSLUCENT).stride);
        assertEquals(24, ExtVertex.layoutFor(tv, true, 0).stride);
        // a plain mask (no per layer sets) is every layer's
        ShaderBridge.TerrainVertex plain = new ShaderBridge.TerrainVertex(new int[0], null, SILDUR);
        for (int code = 0; code <= 5; code++) assertEquals(SILDUR, plain.layerAttributes(code));
        assertEquals(ShaderBridge.FULL, new ShaderBridge.TerrainVertex(new int[0]).layerAttributes(1));
    }

    @Test
    void everyPackedLayoutDecodesBitIdentically() {
        int quads = 64;
        long a = blockQuads(quads, false);
        try {
            for (int mask = 0; mask < 16; mask++) {
                long full = ExtVertex.widen(a, quads * 4, info(quads));
                assertTrue(ExtVertex.midTexFitsShort(full, quads * 4));
                long copy = MemoryUtil.nmemAlloc(32L * quads * 4);
                MemoryUtil.memCopy(full, copy, 32L * quads * 4);
                ExtVertex.Layout l = ExtVertex.packed(mask);
                long packed = ExtVertex.convert(full, quads * 4, l); // frees full
                try {
                    assertTrue(full != packed);
                    CompactVertex.Result r = CompactVertex.compareSide(copy, packed, quads * 4, l);
                    assertEquals(0, r.hard, "mask " + mask + ": " + r.first);
                    assertEquals(quads * 4, r.exact);
                    // what is kept decodes to the full record's floats, bit for bit
                    for (int i = 0; i < quads * 4; i++) {
                        int[] want = ExtVertex.decode(copy + 32L * i, ExtVertex.FULL);
                        int[] got = ExtVertex.decode(packed + (long) l.stride * i, l);
                        for (int k = 0; k < 9; k++) assertEquals(want[k], got[k], "mask " + mask + " vertex " + i + " word " + k);
                        if (l.midTex >= 0) for (int k = 9; k < 13; k++) assertEquals(want[k], got[k]);
                        if (l.tangent >= 0) for (int k = 13; k < 17; k++) assertEquals(want[k], got[k]);
                        if (l.midBlock >= 0) for (int k = 17; k < 21; k++) assertEquals(want[k], got[k]);
                        if (l.color >= 0) for (int k = 21; k < 25; k++) assertEquals(want[k], got[k]);
                    }
                } finally {
                    MemoryUtil.nmemFree(packed);
                    MemoryUtil.nmemFree(copy);
                }
            }
        } finally {
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void meanUvOffTheGridKeepsTheFullRecordScaledExactly() {
        int quads = 32;
        long a = blockQuads(quads, true);
        try {
            long full = ExtVertex.widen(a, quads * 4, info(quads));
            assertFalse(ExtVertex.midTexFitsShort(full, quads * 4));
            long copy = MemoryUtil.nmemAlloc(32L * quads * 4);
            MemoryUtil.memCopy(full, copy, 32L * quads * 4);
            long scaled = ExtVertex.convert(full, quads * 4, ExtVertex.FULL_SCALED); // in place
            try {
                assertEquals(full, scaled);
                CompactVertex.Result r = CompactVertex.compareSide(copy, scaled, quads * 4, ExtVertex.FULL_SCALED);
                assertEquals(0, r.hard, r.first);
                // a broken conversion is caught
                MemoryUtil.memPutFloat(scaled + 12, MemoryUtil.memGetFloat(copy + 12));
                assertEquals(1, CompactVertex.compareSide(copy, scaled, quads * 4, ExtVertex.FULL_SCALED).hard);
            } finally {
                MemoryUtil.nmemFree(scaled);
                MemoryUtil.nmemFree(copy);
            }
        } finally {
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void shortMeanUvOnlyWhereItIsExact() {
        assertTrue(ExtVertex.shortExact(0f));
        assertTrue(ExtVertex.shortExact(65535 / 65536f));
        assertTrue(ExtVertex.shortExact(0.28125f));
        assertFalse(ExtVertex.shortExact(1f)); // 65536 does not fit
        assertFalse(ExtVertex.shortExact(-0f)); // decodes as +0
        assertFalse(ExtVertex.shortExact(-1 / 65536f));
        assertFalse(ExtVertex.shortExact(Float.NaN));
        assertFalse(ExtVertex.shortExact(1 / 131072f));
        assertFalse(ExtVertex.shortExact(0.1f));
    }

    @Test
    void convertSideRunsTheSelfCheckOnceAndReturnsTheSameBytes() {
        int quads = 16;
        long a = blockQuads(quads, false);
        try {
            ExtVertex.Layout l = ExtVertex.packed(SILDUR);
            long plainFull = ExtVertex.widen(a, quads * 4, info(quads));
            long plain = ExtVertex.convert(plainFull, quads * 4, l);
            long checked = CompactVertex.convertSide(ExtVertex.widen(a, quads * 4, info(quads)), quads * 4, l);
            try {
                for (long k = 0; k < (long) quads * 4 * l.stride; k++) {
                    assertEquals(MemoryUtil.memGetByte(plain + k), MemoryUtil.memGetByte(checked + k), "byte " + k);
                }
                assertTrue(CompactVertex.sideCheckLine().startsWith("1 sections, " + quads * 4 + " vertices (0 reading the base stream), 0 mismatches"),
                        CompactVertex.sideCheckLine());
            } finally {
                MemoryUtil.nmemFree(checked);
                MemoryUtil.nmemFree(plain);
            }
        } finally {
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void fixedPointDecodeNeedsThePlainDeclarations() {
        String vanilla = "in vec3 Position;\nin vec4 Color;\nin vec2 UV0;\nin ivec2 UV2;\n";
        assertTrue(CompactVertex.fixedDecodable(vanilla, false));
        assertTrue(CompactVertex.fixedDecodable(vanilla, true));
        // a host's shadow program without texture coordinates needs no UV0 decode
        String shadow = "in vec3 Position;\nin vec4 Color;\n";
        assertTrue(CompactVertex.fixedDecodable(shadow, true));
        assertFalse(CompactVertex.fixedDecodable(shadow, false));
        // any other way of declaring them is left alone (float positions)
        assertFalse(CompactVertex.fixedDecodable("in vec3 Position ;\nin vec2 UV0;\n", true));
        assertFalse(CompactVertex.fixedDecodable("in vec3 Position;\nlayout(location = 2) in vec2 UV0 ;\n", true));
        assertFalse(CompactVertex.fixedDecodable("in vec3 Position;\nin highp vec2 UV0;\n", true));
    }

    @Test
    void smallBaseUnderAPackStreamStaysExactForWhatThePackReads() {
        // the 16 byte base clamps light to [8, 248], but a pack reads UV2 from the pack stream: the base's position,
        // colour (alpha 255) and atlas coordinates decode exactly, and the stream keeps vanilla's light values
        int quads = 16;
        long a = blockQuads(quads, false);
        long b = MemoryUtil.nmemCallocChecked(quads * 4, 32);
        try {
            long full = ExtVertex.widen(a, quads * 4, info(quads));
            try {
                for (int i = 0; i < quads * 4; i++) {
                    assertEquals(MemoryUtil.memGetInt(a + 32L * i + 24), MemoryUtil.memGetInt(full + 32L * i));
                }
            } finally {
                MemoryUtil.nmemFree(full);
            }
            assertTrue(CompactVertex.exactPositions(a, quads * 4, true));
            MeshPrep.compactSmall(a, b, quads * 4, 9, false);
            CompactVertex.Result r = CompactVertex.compare(a, b, quads * 4, 16, 9);
            assertEquals(quads * 4, r.exact);
        } finally {
            MemoryUtil.nmemFree(b);
            MemoryUtil.nmemFree(a);
        }
    }

    // ---------------------------------------------------------------- pack dedup

    @Test
    void dedupLayoutsDropExactlyWhatTheBaseStreamHolds() {
        for (int mask = 0; mask < 16; mask++) {
            ExtVertex.Layout p = ExtVertex.packed(mask);
            boolean colour = (mask & ShaderBridge.ATTR_COLOR) != 0;
            assertSame(p, p.dedup(false, false));
            assertSame(p, p.plain);
            ExtVertex.Layout u = p.dedup(true, false), c = p.dedup(false, true), uc = p.dedup(true, true);
            assertTrue(u.uv2Base && !u.colorBase && u.uv2 < 0 && u.normal == 0);
            assertEquals(p.stride - 4, u.stride, "mask " + mask);
            if (colour) {
                assertTrue(c.colorBase && !c.uv2Base && c.color < 0 && c.readsColor());
                assertEquals(p.stride - 4, c.stride);
                assertEquals(p.stride - 8, uc.stride);
                assertTrue(uc.uv2Base && uc.colorBase);
            } else {
                assertSame(p, c); // nothing to take from the base
                assertSame(u, uc);
            }
            for (ExtVertex.Layout l : new ExtVertex.Layout[]{u, c, uc}) {
                assertSame(p, l.plain);
                assertSame(l, p.dedup(l.uv2Base, l.colorBase)); // canonical: pools compare layouts by identity
                assertEquals(0, l.stride % 4);
                assertFalse(l.full());
                // no gaps or overlaps: Normal (and UV2 where kept) then the attributes
                boolean[] used = new boolean[l.stride];
                int head = l.uv2Base ? 4 : 8;
                for (int b = 0; b < head; b++) used[b] = true;
                for (int[] at : l.attributes) {
                    int bytes = at[2] * ExtVertex.typeBytes(at[3]);
                    assertEquals(0, at[1] % 4);
                    for (int b = at[1]; b < at[1] + bytes; b++) {
                        assertFalse(used[b], l + " byte " + b);
                        used[b] = true;
                    }
                    if (l.colorBase) assertTrue(at[0] != ShaderBridge.EXT_COLOR, l.toString());
                }
                for (boolean b : used) assertTrue(b, l + ": unused byte");
            }
        }
        // the full records never change
        assertSame(ExtVertex.FULL, ExtVertex.FULL.dedup(true, true));
        assertSame(ExtVertex.FULL_SCALED, ExtVertex.FULL_SCALED.dedup(true, true));
        // Sildur's Vibrant per layer (mean UV or tangent, and the colour): 20 bytes, 16 with UV2 from the base, 12 with both
        int solid = ShaderBridge.ATTR_MID_TEX | ShaderBridge.ATTR_COLOR;
        assertEquals(20, ExtVertex.packed(solid).stride);
        assertEquals(16, ExtVertex.packed(solid).dedup(true, false).stride);
        assertEquals(12, ExtVertex.packed(solid).dedup(true, true).stride);
    }

    @Test
    void everyDedupVariantHasItsOwnPools() {
        ExtVertex.Layout p = ExtVertex.packed(SILDUR);
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int base = 0; base < 4; base++) {
            assertEquals(base, Pages.streamOf(base, null));
            assertEquals(base, Pages.streamOf(base, p));
            assertEquals(base, Pages.streamOf(base, ExtVertex.FULL));
            for (ExtVertex.Layout l : new ExtVertex.Layout[]{p, ExtVertex.FULL_SCALED, p.dedup(true, false), p.dedup(true, true), p.dedup(false, true)}) {
                int s = Pages.streamOf(base, l);
                assertTrue(s >= 0 && s < Pages.STREAMS);
                assertEquals(base, s % Pages.FALLBACK); // the base stream (offGrid binding) stays recoverable
                assertTrue(seen.add(s), "stream " + s);
            }
        }
        assertEquals(Pages.STREAMS, seen.size());
    }

    @Test
    void uv2ComesFromTheBaseOnlyWhereItsLightBytesHoldItExactly() {
        long a = blockQuads(4, false);
        try {
            int n = 16;
            assertTrue(MeshPrep.lightInBase(a, n, false));
            assertTrue(MeshPrep.lightInBase(a, n, true)); // block light 0 is kept with pack dedup, sky light is 16 or more
            int[][] cases = {
                    // block, sky, fits the 24 and 28 byte layouts, fits the small ones
                    {0, 0, 1, 0}, {0, 8, 1, 1}, {255, 248, 1, 1}, {7, 7, 1, 0}, {0, 249, 1, 0}, {256, 100, 0, 0},
                    {100, 256, 0, 0}, {-1, 100, 0, 0}, {240, 240, 1, 1}, {240, 4, 1, 0},
            };
            for (int[] c : cases) {
                MemoryUtil.memPutShort(a + 32 * 5 + 24, (short) c[0]);
                MemoryUtil.memPutShort(a + 32 * 5 + 26, (short) c[1]);
                assertEquals(c[2] == 1, MeshPrep.lightInBase(a, n, false), java.util.Arrays.toString(c));
                assertEquals(c[3] == 1, MeshPrep.lightInBase(a, n, true), java.util.Arrays.toString(c));
            }
        } finally {
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void theSwitchKeepsTheEarlierSmallLightClamp() {
        boolean was = CompactVertex.PACK_DEDUP;
        try {
            CompactVertex.PACK_DEDUP = false;
            assertEquals(8, MeshPrep.smallBlockMin());
            assertEquals(248, MeshPrep.smallBlockMax());
            long a = blockQuads(4, false);
            try {
                assertFalse(MeshPrep.lightInBase(a, 16, true)); // block light 0 clamps to 8
            } finally {
                MemoryUtil.nmemFree(a);
            }
            CompactVertex.PACK_DEDUP = true;
            assertEquals(0, MeshPrep.smallBlockMin());
            assertEquals(255, MeshPrep.smallBlockMax());
        } finally {
            CompactVertex.PACK_DEDUP = was;
        }
    }

    private static MeshPrep.Info baseInfo(int code) {
        MeshPrep.Info info = new MeshPrep.Info();
        info.format = Terrain.FORMAT_FIXED;
        info.slot = 9;
        if (code == 16 || code == 20) {
            info.small = true;
            info.floatUV = code == 20;
        } else if (code == -24) info.offGrid = true;
        else if (code == 28) info.wide = true;
        return info;
    }

    @Test
    void dedupRecordsReadTheFullLayoutsValuesThroughEveryBaseLayout() {
        int quads = 32, n = quads * 4;
        for (boolean vanillaColour : new boolean[]{false, true}) {
            long a = blockQuads(quads, false);
            int[] info = info(quads);
            if (vanillaColour) java.util.Arrays.fill(info, quads * 2, info.length, 0);
            long ref = ExtVertex.widen(a, n, info);
            try {
                assertEquals(vanillaColour, MeshPrep.colorInBase(a, ref, n));
                for (int code : new int[]{16, 20, 24, -24, 28}) {
                    MeshPrep.Info bi = baseInfo(code);
                    int stride = bi.stride();
                    long base = MemoryUtil.nmemCalloc(n, 32);
                    try {
                        bi.encodeOnly(a, base, n, 9);
                        assertTrue(MeshPrep.lightInBase(a, n, bi.small));
                        for (int bits = 1; bits < 4; bits++) {
                            ExtVertex.Layout l = ExtVertex.packed(SILDUR).dedup((bits & 1) != 0, (bits & 2) != 0);
                            if (l.colorBase && !vanillaColour) continue;
                            long copy = MemoryUtil.nmemAlloc(32L * n);
                            MemoryUtil.memCopy(ref, copy, 32L * n);
                            long side = ExtVertex.convert(copy, n, l);
                            try {
                                CompactVertex.Result r = CompactVertex.compareSide(ref, side, n, l, base, stride, bi.offGrid);
                                assertEquals(0, r.hard, l + ", base " + code + ": " + r.first);
                                assertEquals(n, r.exact);
                                // a base that does not hold the values is caught: sky light under the small clamp, or
                                // another colour
                                long bad = MemoryUtil.nmemAlloc((long) stride * n);
                                try {
                                    MemoryUtil.memCopy(base, bad, (long) stride * n);
                                    int lo = MeshPrep.baseLightOffset(stride, bi.offGrid), co = MeshPrep.baseColorOffset(stride, bi.offGrid);
                                    if (l.uv2Base) MemoryUtil.memPutByte(bad + (long) stride * 7 + lo + 1, (byte) 3);
                                    else MemoryUtil.memPutByte(bad + (long) stride * 7 + co, (byte) 1);
                                    assertEquals(1, CompactVertex.compareSide(ref, side, n, l, bad, stride, bi.offGrid).hard, l + ", base " + code);
                                } finally {
                                    MemoryUtil.nmemFree(bad);
                                }
                            } finally {
                                MemoryUtil.nmemFree(side);
                            }
                        }
                    } finally {
                        MemoryUtil.nmemFree(base);
                    }
                }
            } finally {
                MemoryUtil.nmemFree(ref);
                MemoryUtil.nmemFree(a);
            }
        }
    }

    @Test
    void convertSideChecksDedupRecordsAgainstTheEncodedBase() {
        int quads = 16, n = quads * 4;
        long a = blockQuads(quads, false);
        long before = MemoryUtil.nmemAlloc(32L * n);
        MemoryUtil.memCopy(a, before, 32L * n);
        try {
            MeshPrep.Info bi = baseInfo(16);
            ExtVertex.Layout l = ExtVertex.packed(SILDUR).dedup(true, false);
            long plain = ExtVertex.convert(ExtVertex.widen(a, n, info(quads)), n, l);
            long checked = CompactVertex.convertSide(ExtVertex.widen(a, n, info(quads)), n, l, a, bi);
            try {
                for (long k = 0; k < (long) n * l.stride; k++) {
                    assertEquals(MemoryUtil.memGetByte(plain + k), MemoryUtil.memGetByte(checked + k), "byte " + k);
                }
                assertTrue(CompactVertex.sideCheckLine().startsWith("1 sections, " + n + " vertices (" + n + " reading the base stream), 0 mismatches"),
                        CompactVertex.sideCheckLine());
            } finally {
                MemoryUtil.nmemFree(checked);
                MemoryUtil.nmemFree(plain);
            }
            // the BLOCK vertices are left as they were (the base is encoded into scratch memory)
            for (long k = 0; k < 32L * n; k++) assertEquals(MemoryUtil.memGetByte(before + k), MemoryUtil.memGetByte(a + k), "block byte " + k);
        } finally {
            MemoryUtil.nmemFree(before);
            MemoryUtil.nmemFree(a);
        }
    }
}
