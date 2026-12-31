package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MeshLayoutTest {
    @Test
    void aShaderSwitchCanStillReadTheOriginalVerticesAfterStaging() {
        int vertices = 16;
        long a = MemoryUtil.nmemAllocChecked(32L * vertices);
        long out = MemoryUtil.nmemAllocChecked(28L * vertices + 4);
        try {
            for (int i = 0; i < vertices * 32; i++) MemoryUtil.memPutByte(a + i, (byte) (i * 37));
            MemoryUtil.memPutInt(out + 28L * vertices, 0x12345678);
            MeshPrep.compact(a, out, vertices, 201);
            for (int i = 0; i < vertices * 32; i++) {
                assertEquals((byte) (i * 37), MemoryUtil.memGetByte(a + i));
            }
            for (int i = 0; i < vertices; i++) {
                for (int j = 0; j < 24; j++) {
                    assertEquals(MemoryUtil.memGetByte(a + 32L * i + j), MemoryUtil.memGetByte(out + 28L * i + j));
                }
                assertEquals((byte) 201, MemoryUtil.memGetByte(out + 28L * i + 26));
            }
            assertEquals(0x12345678, MemoryUtil.memGetInt(out + 28L * vertices));
            // If the old mapping disappeared, a new compact upload can use a different slot.
            MeshPrep.patchSlot(out, vertices, Terrain.FORMAT_COMPACT, 41);
            MeshPrep.compact(a, a, vertices, 41);
            for (int i = 0; i < vertices * 28; i++) {
                assertEquals(MemoryUtil.memGetByte(out + i), MemoryUtil.memGetByte(a + i));
            }
        } finally {
            MemoryUtil.nmemFree(out);
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void compactGridKeepsTintLightAtlasAndAllBlockSixteenths() {
        int n = 257;
        long base = MemoryUtil.nmemAllocChecked(n * 32L);
        try {
            for (int i = 0; i < n; i++) {
                long p = base + i * 32L;
                MemoryUtil.memPutFloat(p, i / 16f);
                MemoryUtil.memPutFloat(p + 4, -0.25f);
                MemoryUtil.memPutFloat(p + 8, 15.001f);
                MemoryUtil.memPutInt(p + 12, 0xff102030);
                MemoryUtil.memPutLong(p + 16, 0x189abcdef1234567L + i);
                MemoryUtil.memPutInt(p + 24, 0x00f00024);
            }
            MeshPrep.compact(base, base, n, 244, Terrain.FORMAT_FIXED);
            for (int i = 0; i < n; i++) {
                long p = base + i * 24L;
                assertEquals(i / 16f, MemoryUtil.memGetShort(p) / (float) MemoryUtil.memGetShort(p + 6));
                assertEquals(-0.25f, MemoryUtil.memGetShort(p + 2) / (float) MemoryUtil.memGetShort(p + 6));
                assertEquals(15 + 1 / 1024f, MemoryUtil.memGetShort(p + 4) / (float) MemoryUtil.memGetShort(p + 6));
                assertEquals(0xff102030, MemoryUtil.memGetInt(p + 8));
                assertEquals(0x189abcdef1234567L + i, MemoryUtil.memGetLong(p + 12));
                assertEquals(0xf4f024, MemoryUtil.memGetInt(p + 20));
            }
        } finally {
            MemoryUtil.nmemFree(base);
        }
    }

    @Test
    void smallVerticesRequireExactAtlasAndKeepLightAndSlotIndependent() {
        long a = MemoryUtil.nmemCallocChecked(256, 32);
        long b = MemoryUtil.nmemCallocChecked(256, 16);
        try {
            float[] bounds = {-1, 0, 0, 16, 16, 16};
            for (int i = 0; i < 256; i++) {
                long p = a + 32L * i;
                MemoryUtil.memPutFloat(p, -0.25f);
                MemoryUtil.memPutFloat(p + 4, i / 16f);
                MemoryUtil.memPutFloat(p + 8, 15.001f);
                MemoryUtil.memPutInt(p + 12, 0xff214365);
                MemoryUtil.memPutFloat(p + 16, 65535 / 65536f);
                MemoryUtil.memPutFloat(p + 20, i / 65536f);
                MemoryUtil.memPutInt(p + 24, i << 16 | (255 - i));
            }
            assertEquals(true, MeshPrep.fitsSmall(a, 256, bounds));
            bounds[0] = -32;
            assertEquals(false, MeshPrep.fitsSmall(a, 256, bounds));
            bounds[0] = -1;
            MemoryUtil.memPutByte(a + 15, (byte) 254);
            assertEquals(false, MeshPrep.fitsSmall(a, 256, bounds));
            MemoryUtil.memPutByte(a + 15, (byte) 255);
            for (float uv : new float[]{Float.NaN, 1f, -0.1f, 0.1f, 1f / 131072}) {
                MemoryUtil.memPutFloat(a + 20, uv);
                assertEquals(false, MeshPrep.fitsSmall(a, 256, bounds));
            }
            MemoryUtil.memPutFloat(a + 20, 0f);
            MeshPrep.Info info = new MeshPrep.Info();
            info.small = true;
            info.encode(a, b, 256, 220);
            info.encode(a, a, 256, 3);
            info.updateSlot(a, 256, 220);
            for (int i = 0; i < 256; i++) {
                long p = a + 16L * i;
                assertEquals(MemoryUtil.memGetLong(b + 16L * i), MemoryUtil.memGetLong(p));
                assertEquals(MemoryUtil.memGetLong(b + 16L * i + 8), MemoryUtil.memGetLong(p + 8));
                assertEquals(-256, MemoryUtil.memGetShort(p));
                assertEquals(i * 64, MemoryUtil.memGetShort(p + 2));
                assertEquals(15 * 1024 + 1, MemoryUtil.memGetShort(p + 4));
                assertEquals(Math.clamp(255 - i, MeshPrep.smallBlockMin(), MeshPrep.smallBlockMax()), MemoryUtil.memGetByte(p + 6) & 255);
                assertEquals(Math.clamp(i, 8, 248), MemoryUtil.memGetByte(p + 7) & 255);
                assertEquals(true, Math.abs(MemoryUtil.memGetShort(p + 6)) > 1024);
                assertEquals(0xdc214365, MemoryUtil.memGetInt(p + 8));
                assertEquals(i << 16 | 65535, MemoryUtil.memGetInt(p + 12));
            }
        } finally {
            MemoryUtil.nmemFree(b);
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void sortedTintKeepsFractionalUvsAndMovesToANewSlot() {
        int n = 256;
        long a = MemoryUtil.nmemAllocChecked(32L * n);
        long b = MemoryUtil.nmemAllocChecked(20L * n + 4);
        try {
            MemoryUtil.memSet(a, 0, 32L * n);
            MemoryUtil.memPutInt(b + 20L * n, 0x12345678);
            for (int i = 0; i < n; i++) {
                long p = a + i * 32L;
                MemoryUtil.memPutFloat(p + 4, 15.001f);
                MemoryUtil.memPutInt(p + 12, 0xff214365);
                MemoryUtil.memPutFloat(p + 16, i / 255f);
                MemoryUtil.memPutFloat(p + 20, (i + 3) / 258f);
                MemoryUtil.memPutShort(p + 24, (short) i);
                MemoryUtil.memPutShort(p + 26, (short) (255 - i));
            }
            float[] bounds = {0, 0, 0, 16, 16, 16};
            assertEquals(false, MeshPrep.fitsSmall(a, n, bounds, false));
            assertEquals(true, MeshPrep.fitsSmall(a, n, bounds, true));
            MemoryUtil.memPutByte(a + 15, (byte) 254);
            assertEquals(false, MeshPrep.fitsSmall(a, n, bounds, true));
            MemoryUtil.memPutByte(a + 15, (byte) 255);
            var info = new MeshPrep.Info();
            info.small = true;
            info.floatUV = true;
            assertEquals(20, info.stride());
            info.encode(a, b, n, 10);
            info.updateSlot(b, n, 210);
            info.encode(a, a, n, 210);
            for (int i = 0; i < n; i++) {
                long p = b + i * 20L;
                assertEquals(15361, MemoryUtil.memGetShort(p + 2));
                assertEquals(Math.clamp(i, MeshPrep.smallBlockMin(), MeshPrep.smallBlockMax()), MemoryUtil.memGetByte(p + 6) & 255);
                assertEquals(Math.clamp(255 - i, 8, 248), MemoryUtil.memGetByte(p + 7) & 255);
                assertEquals(0xd2214365, MemoryUtil.memGetInt(p + 8));
                assertEquals(i / 255f, MemoryUtil.memGetFloat(p + 12) / 65536f);
                assertEquals((i + 3) / 258f, MemoryUtil.memGetFloat(p + 16) / 65536f);
                for (int j = 0; j < 20; j += 4)
                    assertEquals(MemoryUtil.memGetInt(p + j), MemoryUtil.memGetInt(a + i * 20L + j));
            }
            assertEquals(0x12345678, MemoryUtil.memGetInt(b + n * 20L));
        } finally {
            MemoryUtil.nmemFree(b);
            MemoryUtil.nmemFree(a);
        }
    }
}
