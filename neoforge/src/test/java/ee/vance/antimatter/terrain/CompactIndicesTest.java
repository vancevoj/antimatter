package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CompactIndicesTest {
    private static final int[] CORNERS = {0, 1, 2, 2, 3, 0};

    @Test
    void onlyWholeSectionLocalQuadsBelowTheRestartIndexFit() {
        assertTrue(CompactIndices.fits(4, 6));
        assertTrue(CompactIndices.fits(65532, 98298));
        assertFalse(CompactIndices.fits(65536, 98304));
        assertFalse(CompactIndices.fits(5, 6));
        assertFalse(CompactIndices.fits(8, 6));
        assertFalse(CompactIndices.fits(-4, -6));
        assertThrows(IllegalArgumentException.class, () -> CompactIndices.write(0, 16384, null, 0));
        assertThrows(IllegalArgumentException.class, () -> CompactIndices.write(0, 2, new byte[1], 1));
    }

    @Test
    void fullPatternAndFilteredMasksRetainBothTrianglesAndSourceOrder() {
        Random random = new Random(15731);
        byte[] bins = new byte[CompactIndices.MAX_QUADS];
        long buffer = MemoryUtil.nmemAlloc(CompactIndices.PREFIX_BYTES + 16);
        try {
            long start = buffer + 8;
            check(start, bins.length, null, 0);
            check(start, bins.length, bins, 0);
            check(start, 0, bins, -1);
            for (int pass = 0; pass < 64; pass++) {
                int limit = pass % 2 == 0 ? MeshPrep.BINS : FaceBands.BINS;
                int quads = pass < 2 ? bins.length : random.nextInt(bins.length + 1);
                for (int i = 0; i < quads; i++) bins[i] = (byte) random.nextInt(limit);
                check(start, quads, bins, pass == 0 ? -1 : pass == 1 ? 1 << 30 : random.nextInt());
            }
        } finally {
            MemoryUtil.nmemFree(buffer);
        }
    }

    private static void check(long start, int quads, byte[] bins, int mask) {
        MemoryUtil.memSet(start - 8, 0x5a, CompactIndices.PREFIX_BYTES + 16);
        int n = CompactIndices.write(start, quads, bins, mask);
        int expected = 0;
        for (int q = 0; q < quads; q++) {
            if (bins != null && ((mask >>> bins[q]) & 1) == 0) continue;
            for (int v : CORNERS) {
                assertEquals(4 * q + v, Short.toUnsignedInt(MemoryUtil.memGetShort(start + 2L * expected++)));
            }
        }
        assertEquals(expected, n);
        assertEquals(0x5a5a5a5a5a5a5a5aL, MemoryUtil.memGetLong(start - 8));
        assertEquals(0x5a5a5a5a, MemoryUtil.memGetInt(start + 2L * n));
    }
}
