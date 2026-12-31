package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The pack stream record: vanilla's exact UV2 and Normal, then what the shaders format defines per quad. */
class ExtVertexTest {
    private static void vertex(long p, float x, float y, float z, int abgr, float u, float v) {
        MemoryUtil.memPutFloat(p, x);
        MemoryUtil.memPutFloat(p + 4, y);
        MemoryUtil.memPutFloat(p + 8, z);
        MemoryUtil.memPutInt(p + 12, abgr);
        MemoryUtil.memPutFloat(p + 16, u);
        MemoryUtil.memPutFloat(p + 20, v);
        MemoryUtil.memPutInt(p + 24, 0x00F000F0);
        MemoryUtil.memPutInt(p + 28, 0x00007F00 | 7 << 24); // normal +Y, slot 7
    }

    @Test
    void topFaceOfABlock() {
        long a = MemoryUtil.nmemAlloc(128);
        long w = 0;
        try {
            // the top face of the block at (3, 4, 5) in its section, vanilla's corner order, UVs of one sprite
            vertex(a, 3, 5, 5, 0xFF808080, 0.25f, 0.5f);
            vertex(a + 32, 3, 5, 6, 0xFF808080, 0.25f, 0.5625f);
            vertex(a + 64, 4, 5, 6, 0xFF808080, 0.3125f, 0.5625f);
            vertex(a + 96, 4, 5, 5, 0xFF808080, 0.3125f, 0.5f);
            int pos = 3 | 4 << 4 | 5 << 8 | ExtVertex.HAS_POS;
            int[] info = {pos, ExtVertex.material(10264, false, 7),
                    0x33224411, 0x44224411, 0x55224411, 0xFF224411};
            w = ExtVertex.widen(a, 4, info);
            int s = ExtVertex.STRIDE;
            for (int k = 0; k < 4; k++) {
                long d = w + (long) s * k;
                // vanilla's UV2 exactly, its normal without the slot byte
                assertEquals(0x00F000F0, MemoryUtil.memGetInt(d + ExtVertex.UV2));
                assertEquals(0x00007F00, MemoryUtil.memGetInt(d + ExtVertex.NORMAL));
                assertEquals(10265, MemoryUtil.memGetShort(d + 8) & 0xFFFF); // id + 1
                assertEquals(2, MemoryUtil.memGetShort(d + 10)); // block: render type 0, stored + 2
                assertEquals(0.28125f, MemoryUtil.memGetFloat(d + 12));
                assertEquals(0.53125f, MemoryUtil.memGetFloat(d + 16));
                assertEquals(7, MemoryUtil.memGetByte(d + 27)); // light emission
                assertEquals(info[2 + k], MemoryUtil.memGetInt(d + 28)); // the pack's colour as recorded
            }
            // tangent along +x (u grows with x), handedness from the bitangent
            assertEquals(127, MemoryUtil.memGetByte(w + 20));
            assertEquals(0, MemoryUtil.memGetByte(w + 21));
            assertEquals(0, MemoryUtil.memGetByte(w + 22));
            // corner (3, 5, 5) is half a block from the centre (3.5, 4.5, 5.5) on every axis: 32/64
            assertEquals(32, MemoryUtil.memGetByte(w + 24));
            assertEquals(-32, MemoryUtil.memGetByte(w + 25));
            assertEquals(32, MemoryUtil.memGetByte(w + 26));
        } finally {
            MemoryUtil.nmemFree(a);
            if (w != 0) {
                MemoryUtil.nmemFree(w);
            }
        }
    }

    /** The side of falling water: the game writes +Y, a pack gets where the face looks. The same face of a block keeps the game's. */
    @Test
    void aFluidsSideLooksSideways() {
        long a = MemoryUtil.nmemAlloc(128);
        try {
            // the east side of the block at (3, 4, 5), seen from the east
            vertex(a, 4, 5, 6, 0xFFFFFFFF, 0.25f, 0.5f);
            vertex(a + 32, 4, 4, 6, 0xFFFFFFFF, 0.25f, 0.5625f);
            vertex(a + 64, 4, 4, 5, 0xFFFFFFFF, 0.3125f, 0.5625f);
            vertex(a + 96, 4, 5, 5, 0xFFFFFFFF, 0.3125f, 0.5f);
            int pos = 3 | 4 << 4 | 5 << 8 | ExtVertex.HAS_POS;
            for (boolean fluid : new boolean[]{true, false}) {
                long w = ExtVertex.widen(a, 4, new int[]{pos, ExtVertex.material(8, fluid, 0), -1, -1, -1, -1});
                for (int k = 0; k < 4; k++) {
                    assertEquals(fluid ? 0x0000007F : 0x00007F00, MemoryUtil.memGetInt(w + (long) ExtVertex.STRIDE * k + ExtVertex.NORMAL));
                }
                MemoryUtil.nmemFree(w);
            }
        } finally {
            MemoryUtil.nmemFree(a);
        }
    }

    @Test
    void movedCopyKeepsItsCorners() {
        long a = MemoryUtil.nmemAlloc(256);
        long w = 0;
        try {
            // the top face of the block at (3, 4, 5): the block's own quad (moved), then its copy for the pack's layer,
            // whose corners the mesher put on the block centre (keeping the real ones as offsets)
            float[][] corners = {{3, 5, 5}, {3, 5, 6}, {4, 5, 6}, {4, 5, 5}};
            float[][] uv = {{0.25f, 0.5f}, {0.25f, 0.5625f}, {0.3125f, 0.5625f}, {0.3125f, 0.5f}};
            int[] offs = new int[8];
            for (int k = 0; k < 4; k++) {
                vertex(a + 32L * k, corners[k][0], corners[k][1], corners[k][2], 0xFF808080, uv[k][0], uv[k][1]);
                vertex(a + 128 + 32L * k, 3.5f, 4.5f, 5.5f, 0xFF808080, uv[k][0], uv[k][1]);
                int ox = Math.round((3.5f - corners[k][0]) * 64), oy = Math.round((4.5f - corners[k][1]) * 64), oz = Math.round((5.5f - corners[k][2]) * 64);
                offs[4 + k] = (ox & 0xFF) | (oy & 0xFF) << 8 | (oz & 0xFF) << 16 | 1 << 24;
            }
            int pos = 3 | 4 << 4 | 5 << 8 | ExtVertex.HAS_POS;
            int[] info = new int[4 + 8 + 8];
            info[0] = pos;
            info[1] = ExtVertex.material(20, false, 0, ExtVertex.MOVED);
            info[2] = pos;
            info[3] = ExtVertex.material(20, false, 0, ExtVertex.MOVED_COPY);
            System.arraycopy(offs, 0, info, 12, 8);
            w = ExtVertex.widen(a, 8, info);
            int s = ExtVertex.STRIDE;
            for (int k = 0; k < 4; k++) {
                long own = w + (long) s * k;
                long copy = w + (long) s * (4 + k);
                // UV2 and Normal as vanilla wrote them in both
                assertEquals(MemoryUtil.memGetInt(a + 32L * k + 24), MemoryUtil.memGetInt(own));
                assertEquals(MemoryUtil.memGetInt(a + 128 + 32L * k + 24), MemoryUtil.memGetInt(copy));
                assertEquals(16, MemoryUtil.memGetByte(own + 27)); // moved: the pack's program hides it
                assertEquals(32, MemoryUtil.memGetByte(copy + 27)); // the copy
                // both carry the same id, mid UV, tangent and offsets: the copy's real corners are centre minus offset
                for (int b = 8; b < 27; b++) {
                    assertEquals(MemoryUtil.memGetByte(own + b), MemoryUtil.memGetByte(copy + b), "pack byte " + b);
                }
                for (int c = 0; c < 3; c++) {
                    // the copy's base vertex is the block centre
                    float back = MemoryUtil.memGetFloat(a + 128 + 32L * k + 4L * c) - MemoryUtil.memGetByte(copy + 24 + c) / 64f;
                    assertEquals(corners[k][c], back, "corner " + k + " axis " + c);
                }
            }
            assertEquals(127, MemoryUtil.memGetByte(w + 4L * s + 20)); // the copy's tangent from its real corners (+x)
        } finally {
            MemoryUtil.nmemFree(a);
            if (w != 0) {
                MemoryUtil.nmemFree(w);
            }
        }
    }

    @Test
    void unrecordedQuadKeepsVanillaColour() {
        long a = MemoryUtil.nmemAlloc(128);
        long w = 0;
        try {
            for (int k = 0; k < 4; k++) {
                vertex(a + 32L * k, k & 1, 0, k >> 1, 0x7F102030, 0, 0);
            }
            w = ExtVertex.widen(a, 4, null);
            assertEquals(0, MemoryUtil.memGetShort(w + 8)); // no id
            assertEquals(2, MemoryUtil.memGetShort(w + 10)); // still marks pack data
            assertEquals(0xFF102030, MemoryUtil.memGetInt(w + 28)); // vanilla's colour, smooth lighting 1
        } finally {
            MemoryUtil.nmemFree(a);
            if (w != 0) {
                MemoryUtil.nmemFree(w);
            }
        }
    }

    @Test
    void attributesStayInsideTheRecord() {
        int stride = ExtVertex.STRIDE;
        assertEquals(8 + ee.vance.antimatter.api.ShaderBridge.EXT_STRIDE_BYTES, stride);
        assertEquals(0, stride % 4);
        boolean[] used = new boolean[stride];
        // UV2 (2 shorts) and Normal (3 bytes and the pad)
        for (int b = 0; b < 8; b++) {
            used[b] = true;
        }
        java.util.Set<Integer> locations = new java.util.HashSet<>();
        for (int[] at : ExtVertex.ATTRIBUTES) {
            int bytes = at[2] * ExtVertex.typeBytes(at[3]);
            org.junit.jupiter.api.Assertions.assertTrue(at[1] >= 8, "attribute " + at[0] + " overlaps UV2 or Normal");
            org.junit.jupiter.api.Assertions.assertTrue(at[1] + bytes <= stride, "attribute " + at[0] + " ends past the record");
            assertEquals(0, at[1] % 4, "attribute " + at[0] + " not 4 byte aligned");
            org.junit.jupiter.api.Assertions.assertTrue(locations.add(at[0]), "location " + at[0] + " used twice");
            org.junit.jupiter.api.Assertions.assertTrue(at[0] > 8 && at[0] < 16, "location " + at[0] + " collides with the store's own or exceeds 16");
            for (int b = at[1]; b < at[1] + bytes; b++) {
                org.junit.jupiter.api.Assertions.assertFalse(used[b], "byte " + b + " read by two attributes");
                used[b] = true;
            }
        }
        for (int b = 0; b < stride; b++) {
            org.junit.jupiter.api.Assertions.assertTrue(used[b], "byte " + b + " written but never read (stride too large)");
        }
        assertEquals(32, Terrain.strideOf(Terrain.FORMAT_BLOCK));
        assertEquals(28, Terrain.strideOf(Terrain.FORMAT_COMPACT));
    }

    @Test
    void everyVertexWrittenWhateverTheCount() {
        // 0 to 9 vertices (a count that is not a multiple of 4 never comes from QUADS meshes, but must stay in bounds)
        for (int n = 0; n < 10; n++) {
            long a = MemoryUtil.nmemAlloc(Math.max(1, 32L * n));
            long w = 0;
            try {
                for (int k = 0; k < n; k++) {
                    vertex(a + 32L * k, k, 0, 0, 0xFF000000 | k, 0, 0);
                }
                w = ExtVertex.widen(a, n, new int[0]); // an info array too short for the mesh: defaults, no overrun
                for (int k = 0; k < n; k++) {
                    long d = w + (long) ExtVertex.STRIDE * k;
                    assertEquals(0x00F000F0, MemoryUtil.memGetInt(d));
                    org.junit.jupiter.api.Assertions.assertNotEquals(0, MemoryUtil.memGetShort(d + 10), "vertex " + k + " of " + n);
                }
            } finally {
                MemoryUtil.nmemFree(a);
                if (w != 0) {
                    MemoryUtil.nmemFree(w);
                }
            }
        }
    }
}
