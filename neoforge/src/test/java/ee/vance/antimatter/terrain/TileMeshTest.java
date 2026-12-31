package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import static org.junit.jupiter.api.Assertions.*;

class TileMeshTest {
    private static void face(long p, int x, int y, int light) {
        for (int i = 0; i < 4; i++, p += 32) {
            int dx = i == 1 || i == 2 ? 1 : 0, dy = i >= 2 ? 1 : 0;
            MemoryUtil.memPutFloat(p, x + dx);
            MemoryUtil.memPutFloat(p + 4, y + dy);
            MemoryUtil.memPutFloat(p + 8, 16);
            MemoryUtil.memPutInt(p + 12, -1);
            MemoryUtil.memPutFloat(p + 16, (3 + dx) / 16f);
            MemoryUtil.memPutFloat(p + 20, (9 - dy) / 16f);
            MemoryUtil.memPutInt(p + 24, light);
            MemoryUtil.memPutInt(p + 28, 0x7f0000);
        }
    }

    private static void rectangle(long p, int x, int y, int w, int h) {
        for (int i = 0; i < 4; i++, p += 32) {
            int dx = i == 1 || i == 2 ? 1 : 0, dy = i >= 2 ? 1 : 0;
            assertEquals((float) (x + w * dx), MemoryUtil.memGetFloat(p));
            assertEquals((float) (y + h * dy), MemoryUtil.memGetFloat(p + 4));
            assertEquals(16f, MemoryUtil.memGetFloat(p + 8));
            int u = -(int) MemoryUtil.memGetFloat(p + 16) - 4194304;
            int v = -(int) MemoryUtil.memGetFloat(p + 20) - 4194304;
            assertEquals(dx, u & 1);
            assertEquals(1 - dy, v & 1);
            assertEquals(w, 1 + (u >> 1 & 15));
            assertEquals(h, 1 + (v >> 1 & 15));
            assertEquals(3, u >>> 13);
            assertEquals(8, v >>> 13);
        }
    }

    @Test
    void stemFirstDoesNotSplitTheBarOrFillTheCorners() {
        long src = MemoryUtil.nmemAllocChecked(12 * 128);
        MeshPrep.Info mesh = null;
        try {
            int q = 0;
            for (int y = 0; y < 2; y++) for (int x = 3; x < 5; x++) face(src + 128L * q++, x, y, 176);
            for (int x = 0; x < 8; x++) face(src + 128L * q++, x, 2, 176);
            mesh = TileMesh.prepare(src, q, 0, 17, Terrain.FORMAT_COMPACT);
            assertNotNull(mesh);
            assertEquals(8, mesh.tileVertices);
            assertTrue(mesh.compactOnCopy);
            rectangle(mesh.tiles, 3, 0, 2, 2);
            rectangle(mesh.tiles + 128, 0, 2, 8, 1);
            assertEquals(3f / 16, MemoryUtil.memGetFloat(src + 16));
        } finally {
            if (mesh != null) mesh.freeSide();
            MemoryUtil.nmemFree(src);
        }
    }

    @Test
    void fullPlaneRespectsLightBoundariesAndClearsTheScratchGrid() {
        long src = MemoryUtil.nmemAllocChecked(256 * 128);
        try {
            for (int pass = 0; pass < 3; pass++) {
                for (int q = 0; q < 256; q++) face(src + 128L * q, q % 16, q / 16,
                        pass == 1 && q / 16 >= 8 ? 96 : 112);
                var mesh = TileMesh.prepare(src, 256, 0, 15, Terrain.FORMAT_COMPACT);
                assertNotNull(mesh);
                try {
                    assertEquals(pass == 1 ? 8 : 4, mesh.tileVertices);
                    rectangle(mesh.tiles, 0, 0, 16, pass == 1 ? 8 : 16);
                    if (pass == 1) rectangle(mesh.tiles + 128, 0, 8, 16, 8);
                } finally {
                    mesh.freeSide();
                }
            }
        } finally {
            MemoryUtil.nmemFree(src);
        }
    }

    @Test
    void overlapsAndUnevenLightingStayUnmerged() {
        long src = MemoryUtil.nmemAllocChecked(16 * 128);
        try {
            for (int q = 0; q < 16; q++) face(src + 128L * q, q % 8, 0, 160);
            assertNull(TileMesh.prepare(src, 16, 0, 0, Terrain.FORMAT_COMPACT));
            for (int q = 0; q < 16; q++) {
                face(src + 128L * q, q, 0, 160);
                MemoryUtil.memPutInt(src + 128L * q + 56, 112);
            }
            assertNull(TileMesh.prepare(src, 16, 0, 0, Terrain.FORMAT_COMPACT));
        } finally {
            MemoryUtil.nmemFree(src);
        }
    }
}
