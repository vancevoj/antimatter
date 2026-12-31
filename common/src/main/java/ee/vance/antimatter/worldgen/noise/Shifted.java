package ee.vance.antimatter.worldgen.noise;

import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.synth.GradientNoise;

/**
 * Noise whose places are pushed around by two other noises (climate and the shape of the land), for a level square of points. The game asks it point by
 * point; here the layers go over all points at once, with the same numbers in the same order.
 */
final class Shifted {
    private static final double SAFE = 1.6E7;

    /**
     * out holds the shift along x and receives the values, shiftZ holds the shift along z. False: not for this volume.
     */
    static boolean fill(Perlin.Layer[] layers, DensityBuffer out, DensityBuffer shiftZ, DensityVolume v, double xzScale, double yScale, double[][] places) {
        int n = v.size(), nx = v.sizeX(), nz = v.sizeZ();
        if (v.sizeY() != 1) return false;
        double[] px = places[0] == null || places[0].length < n ? places[0] = new double[Mth.smallestEncompassingPowerOfTwo(n)] : places[0];
        double[] pz = places[1] == null || places[1].length < n ? places[1] = new double[Mth.smallestEncompassingPowerOfTwo(n)] : places[1];
        float[] a = out.asArrayUnsafe(), b = shiftZ.asArrayUnsafe();
        double most = 0;
        for (int x = 0, i = 0; x < nx; x++) {
            double baseX = v.blockX(x) * xzScale;
            for (int z = 0; z < nz; z++, i++) {
                px[i] = baseX + a[i];
                pz[i] = v.blockZ(z) * xzScale + b[i];
                most = Math.max(most, Math.max(Math.abs(px[i]), Math.abs(pz[i])));
            }
        }
        double y = v.minBlockY() * yScale;
        for (Perlin.Layer l : layers) if (l.smear != 0 || !(most * l.xzScale < SAFE)) return false;   // so far out the game wraps places around
        java.util.Arrays.fill(a, 0, n, 0.0F);
        for (Perlin.Layer l : layers) add(l, a, px, pz, y, n);
        return true;
    }

    private static void add(Perlin.Layer l, float[] out, double[] px, double[] pz, double height, int n) {
        int[] pairs = l.tables.pairs, gradients = l.tables.gradients;
        double frequency = l.xzScale, ox = l.offsetX, oz = l.offsetZ;
        double y = GradientNoise.wrap(height * l.yScale) + l.offsetY;
        int floorY = Mth.floor(y);
        float ry = (float) (y - floorY), ay = Perlin.smooth(ry), amplitude = l.amplitude;
        for (int i = 0; i < n; i++) {
            double x = px[i] * frequency + ox, z = pz[i] * frequency + oz;
            int floorX = Mth.floor(x), floorZ = Mth.floor(z);
            float rx = (float) (x - floorX), rz = (float) (z - floorZ);
            out[i] = out[i] + amplitude * Perlin.point(pairs, gradients, floorX, floorY, floorZ, rx, ry, rz, Perlin.smooth(rx), ay, Perlin.smooth(rz));
        }
    }

    private Shifted() {}
}
