package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Geometry checks for the opt-in refinement of terrain.faceSkip. */
class FaceBandsTest {
    private static final float[][] CROSS = {{0, 0, 0}, {0, 1, 0}, {1, 1, 1}, {1, 0, 1}};

    @Test
    void facePassBoundsAndPresentMaskMatchIndependentScans() {
        int count = 256;
        Random random = new Random(12821);
        long base = MemoryUtil.nmemAllocChecked(128L * count);
        try {
            for (int q = 0; q < count; q++) {
                for (int v = 0; v < 4; v++) {
                    long p = base + q * 128L + v * 32L;
                    MemoryUtil.memPutFloat(p, q % 2 == 0 ? CROSS[v][0] : random.nextFloat() * 20 - 2);
                    MemoryUtil.memPutFloat(p + 4, q % 2 == 0 ? CROSS[v][1] : random.nextFloat() * 20 - 2);
                    MemoryUtil.memPutFloat(p + 8, q % 2 == 0 ? 3 : random.nextFloat() * 20 - 2);
                }
            }
            for (int n = 1; n <= count; n++) {
                var info = new MeshPrep.Info();
                MeshPrep.quadBins(base, n, info, n % 3 == 0, n % 3 == 1);
                int mask = 0;
                for (byte bin : info.qbins) mask |= 1 << bin;
                assertEquals(mask, info.present);
                for (int axis = 0; axis < 3; axis++) {
                    float lo = Float.POSITIVE_INFINITY, hi = Float.NEGATIVE_INFINITY;
                    for (int i = 0; i < n * 4; i++) {
                        float coord = MemoryUtil.memGetFloat(base + i * 32L + axis * 4);
                        if (coord < lo) lo = coord;
                        if (coord > hi) hi = coord;
                    }
                    assertEquals(lo, info.bounds[axis]);
                    assertEquals(hi, info.bounds[axis + 3]);
                }
            }
        } finally {
            MemoryUtil.nmemFree(base);
        }
    }

    @Test
    void bothWindingsBothDiagonalsAndAnyStartingCorner() {
        for (int sign : new int[]{-1, 1}) {
            for (int step : new int[]{-1, 1}) {
                for (int first = 0; first < 4; first++) {
                    float[] v = new float[12];
                    for (int i = 0; i < 4; ++i) {
                        float[] a = CROSS[(first + i * step) & 3];
                        v[3 * i] = 8 + sign * a[0];
                        v[3 * i + 1] = a[1];
                        v[3 * i + 2] = 8 + a[2];
                    }
                    int dir = FaceBands.card(v[0], v[1], v[2], v[3], v[4], v[5],
                            v[6], v[7], v[8], v[9], v[10], v[11]);
                    assertEquals((sign == 1 ? 7 : 9) + (step == 1 ? 1 : 0), dir);
                }
            }
        }
    }

    @Test
    void nonPlanarSlantedAndTwistedCardsStayVisible() {
        assertEquals(0, FaceBands.card(0,0,0, 0,1,0, 1,1,1, 1,0,.99f));
        assertEquals(0, FaceBands.card(0,0,0, 0,1,0, .9f,1,1, .9f,0,1));
        assertEquals(0, FaceBands.card(0,0,0, 0,1,0, 1,0,1, 1,1,1));
        assertEquals(0, FaceBands.card(0,0,0, 0,1,0, 1,0,1, 1,0,1));
        assertEquals(0, FaceBands.card(0,0,0, 0,1,0, 1,Float.NaN,1, 1,0,1));
    }

    @Test
    void opaqueMeshRetainsOrderAndCanRevertToSectionWideCulling() {
        // Two opposite card sides and three east faces in the same section.
        long start = MemoryUtil.nmemAlloc(5 * 128);
        try {
            for (int quad = 0; quad < 5; ++quad) {
                for (int v = 0; v < 4; ++v) {
                    float[] a = CROSS[(quad == 1 ? -v : v) & 3];
                    long p = start + 128L * quad + 32L * v;
                    MemoryUtil.memPutFloat(p, quad < 2 ? a[0] : 1 + 7 * (quad - 2));
                    MemoryUtil.memPutFloat(p + 4, a[1]);
                    MemoryUtil.memPutFloat(p + 8, a[2]);
                }
            }
            MeshPrep.Info info = new MeshPrep.Info();
            MeshPrep.quadBins(start, 5, info, true);
            assertArrayEquals(new byte[]{18, 17, 6, 16, 26}, info.qbins);
            int detailed = FaceBins.visible(info.planes, 0, 0, 0, 8, 10, -4, true);
            assertEquals(1 | 1 << 18 | 1 << 6 | 1 << 16, detailed);
            int coarse = FaceBins.visible(info.planes, 0, 0, 0, 8, 10, -4, false);
            for (byte bin : info.qbins) assertNotEquals(0, coarse & (1 << bin));
            MeshPrep.Info plants = new MeshPrep.Info();
            MeshPrep.quadBins(start, 5, plants, false, true);
            assertArrayEquals(new byte[]{8, 7, 6, 6, 6}, plants.qbins);
            assertEquals(1 | 1 << 8 | 1 << 6, FaceBins.visible(plants.planes, 0, 0, 0, 8, 10, -4, true));
            assertEquals(1 | 1 << 7, FaceBins.visible(plants.planes, 0, 0, 0, -8, 10, 4, true));
            int restored = FaceBins.visible(plants.planes, 0, 0, 0, 8, 10, -4, false);
            for (byte bin : plants.qbins) assertNotEquals(0, restored & (1 << bin));
            MeshPrep.Info ordinary = new MeshPrep.Info();
            MeshPrep.quadBins(start, 5, ordinary, false);
            assertArrayEquals(new byte[]{0, 0, 6, 6, 6}, ordinary.qbins);
            assertEquals(1, FaceBands.selection(0, 1 << 30));
            assertEquals(0, FaceBands.selection(1 << 30, 1 << 30));
        } finally {
            MemoryUtil.nmemFree(start);
        }
    }

    @Test
    void cachedDecisionsCoverBothDiagonalPlanes() {
        float[] p = new float[FaceBands.BINS];
        for (int i = 1; i < p.length; i++)
            p[i] = (i & 1) == 0 ? Float.POSITIVE_INFINITY : Float.NEGATIVE_INFINITY;
        p[17] = p[18] = 0;
        p[19] = p[20] = 16;
        float[] bounds = new float[10];
        FaceBins.clear(bounds);
        FaceBins.widen(bounds, p);
        // Crossing X-Z while keeping X, Y and Z positive must invalidate the previous mask.
        assertFalse(FaceBins.same(0, 0, 0, bounds, 0, 26, 8, 20, 20, 8, 26, 10));
        Random random = new Random(142);
        int held = 0;
        for (int i = 0; i < 10_000; i++) {
            double x = random.nextDouble(-25, 40), z = random.nextDouble(-25, 40);
            double u = x + random.nextDouble(-10, 10), v = z + random.nextDouble(-10, 10);
            if (FaceBins.same(0, 0, 0, bounds, 0, x, 8, z, u, 8, v, 10)) {
                held++;
                assertEquals(FaceBins.visible(p, 0, 0, 0, x, 8, z), FaceBins.visible(p, 0, 0, 0, u, 8, v));
            }
        }
        assertTrue(held > 0);
    }

    @Test
    void roundedCardOffsetsNeverOmitAFrontFaceWithinTheCachedEyeRange() {
        Random r = new Random(991);
        for (int i = 0; i < 5000; i++) {
            float x = r.nextFloat(0, 15), z = r.nextFloat(0, 15);
            float otherX = x + .9f, otherZ = z + .9f;
            int dir = FaceBands.card(x,0,z, x,1,z, otherX,1,otherZ, otherX,0,otherZ);
            assertEquals(8, dir);
            float[] planes = new float[FaceBands.BINS];
            int bin = FaceBands.band(dir, x - z);
            planes[bin] = x - z;
            double ex = r.nextDouble(-512, 512), ez = ex - (x - z) + r.nextDouble(-3, 3);
            int vis = FaceBins.visible(planes, 0, 0, 0, ex, 10, ez);
            if ((vis & 1 << bin) != 0) continue;
            double nx = (double) otherZ - z, nz = x - (double) otherX;
            assertTrue(nx * (ex + Occlusion.FACE_SLACK - x) + nz * (ez - Occlusion.FACE_SLACK - z) < 0);
        }
    }
}
