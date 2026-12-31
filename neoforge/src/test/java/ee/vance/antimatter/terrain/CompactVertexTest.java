package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompactVertexTest {
    private static final int N = 256;

    @AfterEach
    void restore() {
        CompactVertex.EXACT = false;
        CompactVertex.OFF_GRID = true;
        CompactVertex.resetForTest();
    }

    /** Block grid vertices: sixteenths, opaque tint, atlas coordinates on 2^-16, vanilla light values. */
    private static long grid(int n) {
        long a = MemoryUtil.nmemCallocChecked(n, 32);
        for (int i = 0; i < n; i++) {
            long p = a + 32L * i;
            MemoryUtil.memPutFloat(p, (i % 257) / 16f);
            MemoryUtil.memPutFloat(p + 4, -0.25f + (i % 7) / 64f);
            MemoryUtil.memPutFloat(p + 8, 15.9375f);
            MemoryUtil.memPutInt(p + 12, 0xff000000 | i * 0x10307);
            MemoryUtil.memPutFloat(p + 16, (i * 37 % 65536) / 65536f);
            MemoryUtil.memPutFloat(p + 20, (65535 - i) / 65536f);
            MemoryUtil.memPutShort(p + 24, (short) (i % 16 * 16));
            MemoryUtil.memPutShort(p + 26, (short) (240 - i % 16 * 16));
        }
        return a;
    }

    private static void assertExact(CompactVertex.Result r, int n) {
        assertEquals(0, r.hard, r.first);
        assertEquals(n, r.exact);
        assertEquals(0, r.rounded);
    }

    @Test
    void gridVerticesRoundTripBitExactlyInEveryLayout() {
        for (int stride : new int[]{16, 20, 24, 28}) {
            long a = grid(N);
            long b = MemoryUtil.nmemCallocChecked(N, 32);
            try {
                assertTrue(CompactVertex.exactPositions(a, N, stride <= 20));
                if (stride == 24) MeshPrep.compact(a, b, N, 77, Terrain.FORMAT_FIXED);
                else if (stride == 28) MeshPrep.compact(a, b, N, 77);
                else MeshPrep.compactSmall(a, b, N, 77, stride == 20);
                assertExact(CompactVertex.compare(a, b, N, stride, 77), N);
            } finally {
                MemoryUtil.nmemFree(b);
                MemoryUtil.nmemFree(a);
            }
        }
    }

    @Test
    void inPlaceEncodingIsCheckedAgainstTheOriginal() {
        long a = grid(N);
        try {
            MeshPrep.Info info = new MeshPrep.Info();
            info.format = Terrain.FORMAT_FIXED;
            info.small = true;
            CompactVertex.encodeChecked(info, a, a, N, 5);
            assertTrue(CompactVertex.checkLine().contains(N + " positions exact, 0 rounded"), CompactVertex.checkLine());
            assertTrue(CompactVertex.checkLine().contains(" 0 other mismatches"), CompactVertex.checkLine());
        } finally {
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void checkedEncodingWritesWhatThePlainEncoderWrites() {
        for (int stride : new int[]{16, 20, 24}) {
            long a = grid(N);
            long plain = MemoryUtil.nmemCallocChecked(N, 32);
            long checked = MemoryUtil.nmemCallocChecked(N, 32);
            try {
                CompactVertex.resetForTest();
                MeshPrep.Info info = new MeshPrep.Info();
                info.format = Terrain.FORMAT_FIXED;
                info.small = stride != 24;
                info.floatUV = stride == 20;
                info.encodeOnly(a, plain, N, 33);
                CompactVertex.encodeChecked(info, a, checked, N, 33);
                for (long k = 0; k < (long) N * stride; k++) {
                    assertEquals(MemoryUtil.memGetByte(plain + k), MemoryUtil.memGetByte(checked + k), "stride " + stride + " byte " + k);
                }
                assertTrue(CompactVertex.checkLine().contains(" 0 other mismatches"), CompactVertex.checkLine());
            } finally {
                MemoryUtil.nmemFree(checked);
                MemoryUtil.nmemFree(plain);
                MemoryUtil.nmemFree(a);
            }
        }
    }

    @Test
    void positionsOffTheGridAreRejected() {
        for (float bad : new float[]{0.1f, 1 / 15f, 8 / 9f, 0.8535534f, 15.001f, 1 / 2048f, Float.NaN, 40000f}) {
            long a = grid(N);
            try {
                MemoryUtil.memPutFloat(a + 32L * 100 + 4, bad);
                assertFalse(CompactVertex.exactPositions(a, N, true), "small " + bad);
                assertFalse(CompactVertex.exactPositions(a, N, false), "fixed " + bad);
            } finally {
                MemoryUtil.nmemFree(a);
            }
        }
        // the 24 byte layout halves its scale for large coordinates: still exact on its own grid
        long a = grid(4);
        try {
            MemoryUtil.memPutFloat(a, 100.5f);
            assertTrue(CompactVertex.exactPositions(a, 4, false));
            assertFalse(CompactVertex.exactPositions(a, 4, true));
        } finally {
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void roundedPositionsAreCountedAndOnlyThem() {
        long a = grid(N);
        long b = MemoryUtil.nmemCallocChecked(N, 32);
        try {
            MemoryUtil.memPutFloat(a + 32L * 3, 1 / 15f + 2);
            MeshPrep.compact(a, b, N, 9, Terrain.FORMAT_FIXED);
            CompactVertex.Result r = CompactVertex.compare(a, b, N, 24, 9);
            assertEquals(0, r.hard, r.first);
            assertEquals(1, r.rounded);
            assertTrue(r.maxError > 0 && r.maxError <= 1.0 / 2048);
            // a broken encoder is a hard mismatch, never a rounding
            MemoryUtil.memPutByte(b + 24L * 7 + 9, (byte) 1);
            MemoryUtil.memPutByte(b + 24L * 8 + 22, (byte) 1);
            assertEquals(2, CompactVertex.compare(a, b, N, 24, 9).hard);
        } finally {
            MemoryUtil.nmemFree(b);
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void exactModeKeepsOffGridSectionsAsFloatsAndDefaultRoundsThem() {
        long a = grid(N);
        long b = MemoryUtil.nmemCallocChecked(N, 32);
        try {
            MemoryUtil.memPutFloat(a + 32L * 42, 8 / 9f); // a water surface height
            MeshPrep.Info rounding = new MeshPrep.Info();
            rounding.format = Terrain.FORMAT_FIXED;
            rounding.small = true;
            MeshPrep.gridCheck(rounding, a, N);
            assertTrue(rounding.rounded && rounding.small && !rounding.wide);

            CompactVertex.EXACT = true;
            CompactVertex.OFF_GRID = false; // antimatter.offgridCompact=false: the 28 byte layout
            MeshPrep.Info exact = new MeshPrep.Info();
            exact.format = Terrain.FORMAT_FIXED;
            exact.small = true;
            MeshPrep.gridCheck(exact, a, N);
            assertTrue(exact.wide && !exact.small && !exact.rounded);
            assertEquals(28, exact.stride());
            exact.encodeOnly(a, b, N, 200);
            assertExact(CompactVertex.compare(a, b, N, 28, 200), N);
            exact.updateSlot(b, N, 17);
            assertExact(CompactVertex.compare(a, b, N, 28, 17), N);

            MeshPrep.Info grid = new MeshPrep.Info();
            grid.format = Terrain.FORMAT_FIXED;
            grid.small = true;
            MemoryUtil.memPutFloat(a + 32L * 42, 0.875f);
            MeshPrep.gridCheck(grid, a, N);
            assertTrue(grid.small && !grid.wide && !grid.rounded);
        } finally {
            MemoryUtil.nmemFree(b);
            MemoryUtil.nmemFree(a);
        }
    }

    /** Plant cross model vertices with vanilla's XZ offset ((k / 15 - 0.5) * 0.5): off the 1/1024 grid, atlas UVs exact shorts. */
    private static long plants(int n) {
        long a = grid(n);
        for (int i = 0; i < n; i++) {
            long p = a + 32L * i;
            float off = ((i * 7 % 16) / 15f - 0.5f) * 0.5f;
            MemoryUtil.memPutFloat(p, (i % 16) + (i % 2 == 0 ? 0.14644662f : 0.8535534f) + off);
            MemoryUtil.memPutFloat(p + 8, (i / 16 % 16) + 0.5f - off);
        }
        return a;
    }

    @Test
    void offGridSectionsWithShortUvsKeepExactFloatPositionsAt24Bytes() {
        CompactVertex.EXACT = true;
        long a = plants(N);
        long b = MemoryUtil.nmemCallocChecked(N, 32);
        long c = MemoryUtil.nmemCallocChecked(N, 32);
        try {
            assertFalse(CompactVertex.exactPositions(a, N, true));
            assertFalse(CompactVertex.exactPositions(a, N, false));
            MeshPrep.Info info = new MeshPrep.Info();
            info.format = Terrain.FORMAT_FIXED;
            info.small = true;
            MeshPrep.gridCheck(info, a, N);
            assertTrue(info.offGrid && !info.wide && !info.small && !info.rounded);
            assertEquals(24, info.stride());
            assertEquals(3, info.baseStream());
            info.encodeOnly(a, b, N, 200);
            assertExact(CompactVertex.compare(a, b, N, 24, 200, true), N);
            // positions bit for bit, and the fixed point reading of the same bytes would be wrong (the layout flag matters)
            for (int i = 0; i < N; i++) {
                for (int k = 0; k < 3; k++) {
                    assertEquals(MemoryUtil.memGetInt(a + 32L * i + 4L * k), MemoryUtil.memGetInt(b + 24L * i + 4L * k));
                }
            }
            assertTrue(CompactVertex.compare(a, b, N, 24, 200, false).hard > 0);
            info.updateSlot(b, N, 17);
            assertExact(CompactVertex.compare(a, b, N, 24, 17, true), N);
            // in place (the mesh itself as the destination): the same bytes
            MemoryUtil.memCopy(a, c, 32L * N);
            info.encodeOnly(c, c, N, 17);
            for (int i = 0; i < 24 * N; i += 4) assertEquals(MemoryUtil.memGetInt(b + i), MemoryUtil.memGetInt(c + i), "byte " + i);
            // through the sampled self-check path
            CompactVertex.resetForTest();
            MemoryUtil.memCopy(a, c, 32L * N);
            info.encode(c, c, N, 17);
            assertTrue(CompactVertex.checkLine().contains(N + " positions exact, 0 rounded"), CompactVertex.checkLine());
            assertTrue(CompactVertex.checkLine().contains("0 other mismatches"), CompactVertex.checkLine());
        } finally {
            MemoryUtil.nmemFree(c);
            MemoryUtil.nmemFree(b);
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void offGridSectionsWhoseUvsAreNotExactShortsStayAt28Bytes() {
        CompactVertex.EXACT = true;
        float[] bad = {1f, 0.3f / 65536f + 0.25f, -1 / 65536f, Float.NaN, -4194305f, -0f, Float.POSITIVE_INFINITY, 0x1p-149f};
        for (float uv : bad) {
            long a = plants(N);
            try {
                MemoryUtil.memPutFloat(a + 32L * 99 + 20, uv);
                assertFalse(MeshPrep.uvFitsShort(a, N), "uv " + uv);
                MeshPrep.Info info = new MeshPrep.Info();
                info.format = Terrain.FORMAT_FIXED;
                MeshPrep.gridCheck(info, a, N);
                assertTrue(info.wide && !info.offGrid, "uv " + uv);
                assertEquals(28, info.stride());
                assertEquals(2, info.baseStream());
            } finally {
                MemoryUtil.nmemFree(a);
            }
        }
        long a = plants(N);
        try {
            assertTrue(MeshPrep.uvFitsShort(a, N));
            // the switch keeps 28 bytes; default (not exact) rounds into the fixed point layouts
            CompactVertex.OFF_GRID = false;
            MeshPrep.Info wide = new MeshPrep.Info();
            wide.format = Terrain.FORMAT_FIXED;
            MeshPrep.gridCheck(wide, a, N);
            assertTrue(wide.wide && !wide.offGrid);
            CompactVertex.OFF_GRID = true;
            CompactVertex.EXACT = false;
            MeshPrep.Info rounded = new MeshPrep.Info();
            rounded.format = Terrain.FORMAT_FIXED;
            MeshPrep.gridCheck(rounded, a, N);
            assertTrue(rounded.rounded && !rounded.offGrid && !rounded.wide);
        } finally {
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void theTaggedLightWordReadsAsAPositionWAboveEveryOtherLayout() {
        // every light, sky and slot byte: a finite float above 65536, so the shader divides by 1 and scales UV0
        for (int word = 0; word < 1 << 24; word++) {
            float w = Float.intBitsToFloat(word | MeshPrep.OFF_GRID_TAG << 24);
            if (!(w > 65536f && w >= 0x1p31f && Float.isFinite(w))) throw new AssertionError("word " + word + " reads " + w);
        }
        // the other layouts' w: 1 (three floats), the 24 byte divisor (up to 1024), the small layouts' light short
        // (block light keeps 0..255 with pack dedup: only sky light, the high byte, keeps the magnitude above 1024)
        for (int sky = MeshPrep.SMALL_SKY_MIN; sky <= MeshPrep.SMALL_SKY_MAX; sky++) {
            for (int block = 0; block <= 255; block++) {
                float w = (short) (block | sky << 8);
                assertTrue(Math.abs(w) > 1024f && w <= 65536f);
            }
        }
        String src = CompactVertex.fixedSource("in vec3 Position;\nin vec2 UV0;\nvoid main() {}\n");
        assertTrue(src.contains("bool amSmall() {return abs(Position.w) > 1024.0;}"), src);
        assertTrue(src.contains("Position.w > 65536.0 ? 1.0"), src);
    }

    @Test
    void lightOutsideTheLightMapClampIsTheSameLookup() {
        assertEquals(CompactVertex.lightSeen(0), CompactVertex.lightSeen(8));
        assertEquals(CompactVertex.lightSeen(240), 240);
        assertEquals(CompactVertex.lightSeen(255), CompactVertex.lightSeen(248));
        assertTrue(CompactVertex.lightSeen(9) != CompactVertex.lightSeen(8));
    }
}
