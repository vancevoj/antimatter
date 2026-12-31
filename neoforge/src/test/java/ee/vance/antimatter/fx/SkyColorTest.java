package ee.vance.antimatter.fx;

import ee.vance.antimatter.core.ForeignPatches;
import net.minecraft.util.CubicSampler;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The allocation-free blur gives vanilla's CubicSampler result bit for bit, for sky and every vanilla fog transform. */
class SkyColorTest {
    private static int colour(int x, int y, int z, long seed) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return (int) h & 0xFFFFFF;
    }

    @Test
    void onlyIndependentCameraFluidQueriesCanShareFogSampling() {
        String fog = "Lnet/minecraft/world/level/material/FogType;";
        String camera = "Lnet/minecraft/client/Camera;";
        String fluid = camera + "getFluidInCamera()" + fog;
        String descriptor = "(" + camera + ")" + fog;
        assertTrue(SkyColor.cameraFluidOnly(new ForeignPatches.Hit("other", "hook", descriptor, "Redirect", "INVOKE", fluid, false)));
        assertTrue(SkyColor.cameraFluidOnly(new ForeignPatches.Hit("other", "hook",
                "(" + camera + "Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;)" + fog, "WrapOperation", "INVOKE", fluid, false)));
        assertTrue(SkyColor.cameraFluidOnly(new ForeignPatches.Hit("other", "hook", "(" + fog + ")" + fog, "ModifyExpressionValue", "INVOKE", fluid, false)));
        for (String kind : new String[]{"Inject", "Overwrite", "WrapMethod", "merged", "unreadable"}) {
            assertFalse(SkyColor.cameraFluidOnly(new ForeignPatches.Hit("other", "hook", descriptor, kind, "INVOKE", fluid, false)));
        }
        assertFalse(SkyColor.cameraFluidOnly(new ForeignPatches.Hit("other", "hook", descriptor, "Redirect", "HEAD", fluid, false)));
        assertFalse(SkyColor.cameraFluidOnly(new ForeignPatches.Hit("other", "hook", descriptor, "Redirect", "INVOKE", fluid, true)));
        assertFalse(SkyColor.cameraFluidOnly(new ForeignPatches.Hit("other", "hook", "()V", "Redirect", "INVOKE", fluid, false)));
        assertFalse(SkyColor.cameraFluidOnly(new ForeignPatches.Hit("other", "hook", descriptor, "WrapOperation", "INVOKE",
                "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3", false)));
    }

    @Test
    void bitIdenticalToVanilla() {
        SplittableRandom r = new SplittableRandom(42);
        int[] col = new int[216];
        for (int t = 0; t < 20000; t++) {
            // camera positions anywhere in a world, then vanilla's pos.subtract(2, 2, 2).scale(0.25)
            Vec3 pos = new Vec3((r.nextDouble() - 0.5) * 6.0e7, r.nextDouble() * 400 - 64, (r.nextDouble() - 0.5) * 6.0e7);
            if (t % 3 == 0) {
                pos = new Vec3(r.nextInt(-2000, 2000) + r.nextDouble(), r.nextInt(-64, 320) + 0.5, r.nextInt(-2000, 2000));
            }
            Vec3 vec = pos.subtract(2.0, 2.0, 2.0).scale(0.25);
            long seed = r.nextLong();
            int mode = t % 4;
            // a few blocks of one colour, as real biomes are, or all different
            boolean flat = t % 5 == 0;
            float b = (float) r.nextDouble();
            double fx = mode == 1 ? b * 0.94F + 0.06F : mode == 3 ? 0.15F : 1.0;
            double fy = mode == 1 ? b * 0.94F + 0.06F : mode == 3 ? 0.15F : 1.0;
            double fz = mode == 1 ? b * 0.91F + 0.09F : mode == 3 ? 0.15F : 1.0;
            int i = Mth.floor(vec.x);
            int j = Mth.floor(vec.y);
            int k = Mth.floor(vec.z);
            int n = 0;
            for (int l = 0; l < 6; l++) {
                for (int j1 = 0; j1 < 6; j1++) {
                    for (int l1 = 0; l1 < 6; l1++) {
                        col[n++] = flat ? 0x78A7FF : colour(i - 2 + l, j - 2 + j1, k - 2 + l1, seed);
                    }
                }
            }
            CubicSampler.Vec3Fetcher fetcher = (x, y, z) -> {
                Vec3 c = Vec3.fromRGB24(flat ? 0x78A7FF : colour(x, y, z, seed));
                return switch (mode) {
                    case 1 -> c.multiply((double) (b * 0.94F + 0.06F), (double) (b * 0.94F + 0.06F), (double) (b * 0.91F + 0.09F));
                    case 3 -> c.scale(0.15F);
                    default -> c;
                };
            };
            Vec3 ref = CubicSampler.gaussianSampleVec3(vec, fetcher);
            Vec3 ours = SkyColor.blurColours(col, vec.x, vec.y, vec.z, i, j, k, mode, fx, fy, fz);
            assertEquals(Double.doubleToRawLongBits(ref.x), Double.doubleToRawLongBits(ours.x), "x at " + t);
            assertEquals(Double.doubleToRawLongBits(ref.y), Double.doubleToRawLongBits(ours.y), "y at " + t);
            assertEquals(Double.doubleToRawLongBits(ref.z), Double.doubleToRawLongBits(ours.z), "z at " + t);
            // render.skyTable: the colours as numbers once per cell, the same result bit for bit
            double[] red = new double[216];
            double[] green = new double[216];
            double[] blue = new double[216];
            for (int m = 0; m < 216; m++) {
                Vec3 c = Vec3.fromRGB24(col[m]);
                red[m] = c.x;
                green[m] = c.y;
                blue[m] = c.z;
            }
            Vec3 table = SkyColor.blurTable(red, green, blue, vec.x, vec.y, vec.z, i, j, k, mode, fx, fy, fz);
            assertEquals(Double.doubleToRawLongBits(ref.x), Double.doubleToRawLongBits(table.x), "table x at " + t);
            assertEquals(Double.doubleToRawLongBits(ref.y), Double.doubleToRawLongBits(table.y), "table y at " + t);
            assertEquals(Double.doubleToRawLongBits(ref.z), Double.doubleToRawLongBits(table.z), "table z at " + t);
        }
    }
}
