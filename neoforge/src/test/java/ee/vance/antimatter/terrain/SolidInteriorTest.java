package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SolidInteriorTest {
    // CCW outward corners encoded as 4*y + 2*z + x, matching the mesh worker.
    private static final int[][] FACES = {
            {0,1,3,2}, {4,6,7,5}, {0,4,5,1}, {2,3,7,6}, {0,2,6,4}, {1,5,7,3}
    };

    private static void cube(long p, int x, int y, int z, int rotation) {
        for (int f = 0; f < 6; f++) {
            for (int i = 0; i < 4; i++) {
                int v = FACES[f][(i + rotation) & 3];
                long base = p + f * 128L + i * 32L;
                MemoryUtil.memPutFloat(base, x + (v & 1));
                MemoryUtil.memPutFloat(base + 4, y + (v >> 2));
                MemoryUtil.memPutFloat(base + 8, z + ((v >> 1) & 1));
            }
        }
    }

    private static MeshPrep.Info mark(long p, int count) {
        MeshPrep.Info info = new MeshPrep.Info();
        MeshPrep.quadBins(p, count, info, false);
        info.present = SolidInterior.mark(p, info.qbins, info.present);
        int expected = 0;
        for (byte bin : info.qbins) expected |= 1 << bin;
        assertEquals(expected, info.present);
        return info;
    }

    @Test
    void touchingCubesKeepEveryExteriorFaceInSourceOrderAndRestoreTheInside() {
        long p = MemoryUtil.nmemAllocChecked(12 * 128);
        try {
            for (int b = 1; b <= 6; b++) {
                for (int r = 0; r < 4; r++) {
                    cube(p, 7,7,7, r);
                    int dir = (b & 1) == 0 ? 1 : -1;
                    cube(p + 768, 7 + (b > 4 ? dir : 0), 7 + (b <= 2 ? dir : 0),
                            7 + (b == 3 || b == 4 ? dir : 0), 3 - r);
                    var info = mark(p, 12);
                    for (int q = 0; q < 12; q++) {
                        int original = q % 6 + 1;
                        boolean shared = q == b - 1 || q == 6 + ((b - 1) ^ 1);
                        assertEquals(original + (shared ? SolidInterior.SHIFT : SolidInterior.MID), info.qbins[q]);
                        for (int mask = 1; mask < 128; mask += 2) {
                            int near = SolidInterior.visible(mask, true, 7,7,7);
                            int off = SolidInterior.visible(mask, false, 90,7,7);
                            int far = SolidInterior.visible(mask, true, 90,7,7);
                            near = SolidInterior.slices(near, false, 7,7,7,2);
                            off = SolidInterior.slices(off, false, 90,7,7,2);
                            far = SolidInterior.slices(far, false, 90,7,7,2);
                            boolean visible = (mask & (1 << original)) != 0;
                            assertEquals(visible, (near & (1 << info.qbins[q])) != 0);
                            assertEquals(near, off);
                            assertEquals(visible && !shared, (far & (1 << info.qbins[q])) != 0);
                        }
                    }
                }
            }
        } finally {
            MemoryUtil.nmemFree(p);
        }
    }

    @Test
    void everyFacingPlaneSurvivesAtEveryCameraOnThatAxis() {
        long p = MemoryUtil.nmemAllocChecked(6 * 128);
        try {
            for (int block = 0; block < 16; block++) {
                cube(p, block, block, block, 0);
                var info = mark(p, 6);
                for (int dir = 1; dir <= 6; dir++) {
                    int bit = 1 << info.qbins[dir-1];
                    for (double eye = -8; eye <= 24; eye += 0.25) {
                        double margin = FaceBins.margin(0,0,0,eye,eye,eye);
                        int shift = 1 << dir;
                        assertEquals(bit, bit & SolidInterior.slices(shift, false, eye,eye,eye,margin));
                        int vis = SolidInterior.slices(shift, true, eye,eye,eye,margin);
                        if ((dir & 1) == 0 ? eye > block + 1 - margin : eye < block + margin) {
                            assertEquals(bit, bit & vis);
                        }
                    }
                }
            }
        } finally {
            MemoryUtil.nmemFree(p);
        }
    }

    @Test
    void cachedSliceMasksCannotCrossAPlane() {
        Random r = new Random(1482);
        float[] bounds = new float[FaceBins.BOUNDS];
        for (int dir = 1; dir <= 6; dir++) {
            int present = 1 << (dir + SolidInterior.MID) | 1 << (dir + SolidInterior.FAR);
            FaceBins.clear(bounds);
            SolidInterior.widenSlices(bounds, present);
            for (int i = 0; i < 5000; i++) {
                double x = r.nextDouble(-20,36), y = r.nextDouble(-20,36), z = r.nextDouble(-20,36);
                double a = r.nextDouble(-20,36), b = r.nextDouble(-20,36), c = r.nextDouble(-20,36);
                if (FaceBins.same(0,0,0,bounds,0,x,y,z,a,b,c)) {
                    int old = SolidInterior.slices(127,true,x,y,z,FaceBins.margin(0,0,0,x,y,z));
                    int next = SolidInterior.slices(127,true,a,b,c,FaceBins.margin(0,0,0,a,b,c));
                    assertEquals(old & present, next & present);
                }
            }
        }
    }

    @Test
    void holesPartialFacesAndWrappingNeverSupplyAnOccluder() {
        long p = MemoryUtil.nmemAllocChecked(12 * 128);
        try {
            for (int f = 0; f < 6; f++) {
                cube(p, 0,1,1,0);
                cube(p + 768, 1,1,1,0);
                long corner = p + 768 + 128L*f;
                MemoryUtil.memPutFloat(corner, MemoryUtil.memGetFloat(corner) + .25f);
                assertEquals(6, mark(p, 12).qbins[5]);
            }
            cube(p, 15,1,1,0);
            cube(p + 768, 0,1,2,0);
            assertEquals(0, mark(p, 12).present & SolidInterior.MASK);
            cube(p, 0,0,0,0);
            cube(p + 768, -1,0,0,0);
            assertEquals(0, mark(p, 12).present & SolidInterior.MASK);
            cube(p, 2,2,2,0);
            cube(p + 768, 3,2,2,0);
            assertEquals(6, mark(p, 11).qbins[5]);
        } finally {
            MemoryUtil.nmemFree(p);
        }
    }

    @Test
    void skipLargeOrOpenMeshesWithoutReadingThem() {
        assertEquals(127, SolidInterior.mark(0, new byte[CompactIndices.MAX_QUADS + 1], 127));
        for (int dir = 1; dir <= 6; dir++) {
            int open = 127 ^ (1 << dir);
            assertEquals(open, SolidInterior.mark(0, new byte[12], open));
        }
    }

    @Test
    void nearViewsKeepFacesUntilTheCameraClearsThePadding() {
        int full = 127 | SolidInterior.MASK;
        assertEquals(full, SolidInterior.visible(127, true, -24, 8, 40));
        assertEquals(full, SolidInterior.visible(127, true, 8, 40, -24));
        assertEquals(127, SolidInterior.visible(127, true, 41, 8, 8));
        assertEquals(127, SolidInterior.visible(127, true, 8, -25, 8));
        assertEquals(full, SolidInterior.visible(127, false, 8, 8, 180));
    }

    @Test
    void noCachedExteriorMaskCanFollowTheCameraIndoors() {
        Random r = new Random(1023);
        float[] bounds = new float[FaceBins.BOUNDS];
        FaceBins.clear(bounds);
        SolidInterior.widen(bounds);
        for (int i = 0; i < 10000; i++) {
            double x = r.nextDouble(-80,80), y = r.nextDouble(-80,80), z = r.nextDouble(-80,80);
            double a = r.nextDouble(-60,76), b = r.nextDouble(-60,76), c = r.nextDouble(-60,76);
            if (FaceBins.same(0,0,0, bounds,0, x,y,z,a,b,c)) {
                assertEquals(SolidInterior.visible(127,true,x,y,z),SolidInterior.visible(127,true,a,b,c));
            }
            if (SolidInterior.visible(127,true,x,y,z) == 127) {
                assertFalse(FaceBins.same(0,0,0,bounds,0,x,y,z,8,8,8));
            }
        }
    }
}
