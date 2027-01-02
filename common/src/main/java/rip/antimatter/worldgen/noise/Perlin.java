package rip.antimatter.worldgen.noise;

import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.synth.GradientNoise;
import net.minecraft.world.level.levelgen.synth.NoiseStack;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import net.minecraft.world.level.levelgen.synth.SmearedPerlinNoise;

/**
 * One layer of the game's gradient noise, added to a block of columns. Every sample is worked out with the same numbers in the same order as
 * PerlinNoise.addToVolume and SmearedPerlinNoise.addToVolume, so every bit agrees. What is quicker: everything that only depends on the height is
 * worked out once per layer instead of once per column, two neighbouring entries of the permutation are read at once, gradients are plain numbers
 * instead of objects, and only the heights that are asked for are visited.
 */
public final class Perlin {
    private static final float[] GX = {1, -1, 1, -1, 1, -1, 1, -1, 0, 0, 0, 0, 1, 0, -1, 0};
    private static final float[] GY = {1, 1, -1, -1, 0, 0, 0, 0, 1, -1, 1, -1, 1, -1, 1, -1};
    private static final float[] GZ = {0, 0, 0, 0, 1, 1, -1, -1, 1, 1, -1, -1, 0, 1, 0, -1};
    /** No sample of a layer can be further from zero: the sum over the eight corners of weight times the two largest distances, highest value 1.0364 (searched on a grid of 200 steps per axis, plus what can lie between two grid points). */
    static final float LIMIT = 1.06F;
    /** The same when the height that the gradients see is not the one that the weights see (smeared layers): 1.5353. */
    static final float LIMIT_SMEARED = 1.56F;

    /** What a noise needs besides the game's own fields: entry i holds the permuted values of i and i + 1. */
    static final class Tables {
        final int[] pairs = new int[256], gradients = new int[256];

        Tables(byte[] perms) {
            for (int i = 0; i < 256; i++) {
                int a = perms[i] & 255, b = perms[i + 1 & 255] & 255;
                this.pairs[i] = a | b << 8;
                this.gradients[i] = a & 15 | (b & 15) << 4;
            }
        }
    }

    static Tables tables(GradientNoise noise) {
        Tables t = (Tables) noise.antimatter$tables;
        if (t == null) noise.antimatter$tables = t = new Tables(noise.perms);
        return t;
    }

    /** A layer with its frequency and strength. */
    public static final class Layer {
        final Tables tables;
        final double offsetX, offsetY, offsetZ, xzScale, yScale, smear;
        final float amplitude;

        Layer(PerlinNoise noise, double xzScale, double yScale, float amplitude) {
            this.tables = tables(noise);
            this.offsetX = noise.offsetX;
            this.offsetY = noise.offsetY;
            this.offsetZ = noise.offsetZ;
            this.xzScale = xzScale;
            this.yScale = yScale;
            this.amplitude = amplitude;
            this.smear = noise instanceof SmearedPerlinNoise s ? s.fudgeYScale : 0;
        }

        float limit() {
            return Math.abs(this.amplitude) * (this.smear == 0 || this.smear > 1.001 ? LIMIT : LIMIT_SMEARED);
        }
    }

    /** The layers of a stack in the game's order, or null when it holds something else than these two noises. */
    static Layer[] layers(Object noise, double xzScale, double yScale, float amplitude) {
        if (!(noise instanceof NoiseStack stack) || !stack.getClass().getName().startsWith("net.minecraft.")) return null;
        Layer[] out = new Layer[stack.layers.length];
        for (int i = 0; i < out.length; i++) {
            NoiseStack.Layer l = stack.layers[i];
            Class<?> c = l.noise().getClass();
            if (c != PerlinNoise.class && c != SmearedPerlinNoise.class) return null;
            if (l.noise() instanceof SmearedPerlinNoise s && !(s.fudgeYScale > 0)) return null;
            out[i] = new Layer((PerlinNoise) l.noise(), xzScale * l.frequency(), yScale * l.frequency(), amplitude * l.amplitude());
        }
        return out;
    }

    static float limit(Layer[] layers) {
        double sum = 0;
        for (Layer l : layers) sum += l.limit();
        return (float) (sum * 1.00001);
    }

    /** Working space of one thread for one layer. */
    static final class Space {
        int[] floorY = new int[64], pair0 = new int[64], pair1 = new int[64], ends = new int[64];
        float[] relativeY = new float[64], alphaY = new float[64];

        void size(int n) {
            if (this.floorY.length >= n) return;
            n = Mth.smallestEncompassingPowerOfTwo(n);
            this.floorY = new int[n];
            this.pair0 = new int[n];
            this.pair1 = new int[n];
            this.ends = new int[n];
            this.relativeY = new float[n];
            this.alphaY = new float[n];
        }
    }

    /** Fills floorY, relativeY and alphaY for the heights a to b (not b); returns how often the noise cell changes. */
    private static int heights(Space s, Layer l, int minY, int stepY, int a, int b) {
        int[] floors = s.floorY, ends = s.ends;
        float[] relative = s.relativeY, alpha = s.alphaY;
        double offset = l.offsetY, scale = l.yScale, smear = l.smear;
        int last = 0, runs = 0;
        for (int k = a; k < b; k++) {
            double original = (minY + k * stepY) * scale;
            double y = GradientNoise.wrap(original) + offset;
            int floor = Mth.floor(y);
            if (smear == 0) {
                float r = (float) (y - floor);
                relative[k] = r;
                alpha[k] = r * r * r * (r * (r * 6.0F - 15.0F) + 10.0F);
            } else {
                double r = y - floor;
                float f = (float) r;
                double limit = original >= 0.0 && original < r ? original : r;
                relative[k] = (float) (r - Mth.floor(limit / smear + 1.0E-7F) * smear);
                alpha[k] = f * f * f * (f * (f * 6.0F - 15.0F) + 10.0F);
            }
            floors[k] = floor;
            if (k == a || floor != last) {
                runs++;
                last = floor;
            }
        }
        for (int k = b - 1, end = b; k >= a; k--) {
            if (k < b - 1 && floors[k] != floors[k + 1]) end = k + 1;
            ends[k] = end;
        }
        return runs;
    }

    /**
     * Adds the layer to nx * nz columns of out (column ix * nz + iz starts at that number times height, plus base), for the heights a to b (not b).
     */
    static void add(Layer l, Space s, float[] out, int base, int height, int nx, int nz, int minX, int minZ, int stepX, int stepZ, int minY, int stepY, int a, int b) {
        add(l, s, out, base, height, nx, nz, minX, minZ, stepX, stepZ, minY, stepY, a, b, false);
    }

    /** The game advances X before Z. Our own cell lists advance Z before X. */
    static void add(Layer l, Space s, float[] out, int base, int height, int nx, int nz, int minX, int minZ, int stepX, int stepZ, int minY, int stepY, int a, int b, boolean game) {
        s.size(b);
        int runs = heights(s, l, minY, stepY, a, b);
        boolean everyRow = runs * 2 > b - a;
        int[] pairs = l.tables.pairs, floors = s.floorY, pair0 = s.pair0, pair1 = s.pair1;
        double xz = l.xzScale;
        float amplitude = l.amplitude;
        for (int ix = 0; ix < nx; ix++) {
            double x = GradientNoise.wrap((minX + ix * stepX) * xz) + l.offsetX;
            int floorX = Mth.floor(x);
            float rx = (float) (x - floorX);
            int both = pairs[floorX & 255], x0 = both & 255, x1 = both >> 8;
            float ax = rx * rx * rx * (rx * (rx * 6.0F - 15.0F) + 10.0F);
            for (int k = a; k < b; k++) {
                int floor = floors[k];
                pair0[k] = pairs[x0 + floor & 255];
                pair1[k] = pairs[x1 + floor & 255];
            }
            for (int iz = 0; iz < nz; iz++) {
                double z = GradientNoise.wrap((minZ + iz * stepZ) * xz) + l.offsetZ;
                int floorZ = Mth.floor(z);
                float rz = (float) (z - floorZ);
                float az = rz * rz * rz * (rz * (rz * 6.0F - 15.0F) + 10.0F);
                int o = base + (game ? iz * nx + ix : ix * nz + iz) * height;
                if (everyRow) rows(l.tables.gradients, s, out, o, a, b, floorZ, rx, rz, ax, az, amplitude);
                else runs(l.tables.gradients, s, out, o, a, b, floorZ, rx, rz, ax, az, amplitude);
            }
        }
    }

    /** One column whose noise cell changes at nearly every height. */
    private static void rows(int[] gradients, Space s, float[] out, int o, int a, int b, int floorZ, float rx, float rz, float ax, float az, float amplitude) {
        int[] pair0 = s.pair0, pair1 = s.pair1;
        float[] relative = s.relativeY, alpha = s.alphaY;
        float rx1 = rx - 1.0F, rz1 = rz - 1.0F;
        for (int k = a; k < b; k++) {
            int p = pair0[k], q = pair1[k];
            int g00 = gradients[p + floorZ & 255], g01 = gradients[(p >> 8) + floorZ & 255], g10 = gradients[q + floorZ & 255], g11 = gradients[(q >> 8) + floorZ & 255];
            float ry = relative[k], ry1 = ry - 1.0F, ay = alpha[k];
            int h = g00 & 15, i = g10 & 15, j = g01 & 15, m = g11 & 15;
            float d000 = GX[h] * rx + GZ[h] * rz + GY[h] * ry;
            float d100 = GX[i] * rx1 + GZ[i] * rz + GY[i] * ry;
            float d010 = GX[j] * rx + GZ[j] * rz + GY[j] * ry1;
            float d110 = GX[m] * rx1 + GZ[m] * rz + GY[m] * ry1;
            float e0 = d000 + ax * (d100 - d000), e1 = d010 + ax * (d110 - d010);
            float f0 = e0 + ay * (e1 - e0);
            h = g00 >> 4;
            i = g10 >> 4;
            j = g01 >> 4;
            m = g11 >> 4;
            float d001 = GX[h & 15] * rx + GZ[h & 15] * rz1 + GY[h & 15] * ry;
            float d101 = GX[i & 15] * rx1 + GZ[i & 15] * rz1 + GY[i & 15] * ry;
            float d011 = GX[j & 15] * rx + GZ[j & 15] * rz1 + GY[j & 15] * ry1;
            float d111 = GX[m & 15] * rx1 + GZ[m & 15] * rz1 + GY[m & 15] * ry1;
            float e2 = d001 + ax * (d101 - d001), e3 = d011 + ax * (d111 - d011);
            float f1 = e2 + ay * (e3 - e2);
            out[o + k] = out[o + k] + amplitude * (f0 + az * (f1 - f0));
        }
    }

    /** One column whose noise cell stays the same over several heights. */
    private static void runs(int[] gradients, Space s, float[] out, int o, int a, int b, int floorZ, float rx, float rz, float ax, float az, float amplitude) {
        int[] ends = s.ends;
        float[] relative = s.relativeY, alpha = s.alphaY;
        float rx1 = rx - 1.0F, rz1 = rz - 1.0F;
        for (int k = a; k < b; ) {
            int end = ends[k], p = s.pair0[k], q = s.pair1[k];
            int g00 = gradients[p + floorZ & 255], g01 = gradients[(p >> 8) + floorZ & 255], g10 = gradients[q + floorZ & 255], g11 = gradients[(q >> 8) + floorZ & 255];
            int h = g00 & 15, i = g10 & 15, j = g01 & 15, m = g11 & 15;
            float c000 = GX[h] * rx + GZ[h] * rz, y000 = GY[h];
            float c100 = GX[i] * rx1 + GZ[i] * rz, y100 = GY[i];
            float c010 = GX[j] * rx + GZ[j] * rz, y010 = GY[j];
            float c110 = GX[m] * rx1 + GZ[m] * rz, y110 = GY[m];
            h = g00 >> 4 & 15;
            i = g10 >> 4 & 15;
            j = g01 >> 4 & 15;
            m = g11 >> 4 & 15;
            float c001 = GX[h] * rx + GZ[h] * rz1, y001 = GY[h];
            float c101 = GX[i] * rx1 + GZ[i] * rz1, y101 = GY[i];
            float c011 = GX[j] * rx + GZ[j] * rz1, y011 = GY[j];
            float c111 = GX[m] * rx1 + GZ[m] * rz1, y111 = GY[m];
            for (; k < end; k++) {
                float ry = relative[k], ry1 = ry - 1.0F, ay = alpha[k];
                float d000 = c000 + y000 * ry, d100 = c100 + y100 * ry, d010 = c010 + y010 * ry1, d110 = c110 + y110 * ry1;
                float d001 = c001 + y001 * ry, d101 = c101 + y101 * ry, d011 = c011 + y011 * ry1, d111 = c111 + y111 * ry1;
                float e0 = d000 + ax * (d100 - d000), e1 = d010 + ax * (d110 - d010), e2 = d001 + ax * (d101 - d001), e3 = d011 + ax * (d111 - d011);
                float f0 = e0 + ay * (e1 - e0), f1 = e2 + ay * (e3 - e2);
                out[o + k] = out[o + k] + amplitude * (f0 + az * (f1 - f0));
            }
        }
    }

    static float smooth(float r) {
        return r * r * r * (r * (r * 6.0F - 15.0F) + 10.0F);
    }

    /** One point: which cell, where in it, and the smoothed place in it. */
    static float point(int[] pairs, int[] gradients, int floorX, int floorY, int floorZ, float rx, float ry, float rz, float ax, float ay, float az) {
        int both = pairs[floorX & 255], p = pairs[(both & 255) + floorY & 255], q = pairs[(both >> 8) + floorY & 255];
        int g00 = gradients[p + floorZ & 255], g01 = gradients[(p >> 8) + floorZ & 255], g10 = gradients[q + floorZ & 255], g11 = gradients[(q >> 8) + floorZ & 255];
        float rx1 = rx - 1.0F, ry1 = ry - 1.0F, rz1 = rz - 1.0F;
        int h = g00 & 15, i = g10 & 15, j = g01 & 15, m = g11 & 15;
        float d000 = GX[h] * rx + GZ[h] * rz + GY[h] * ry, d100 = GX[i] * rx1 + GZ[i] * rz + GY[i] * ry;
        float d010 = GX[j] * rx + GZ[j] * rz + GY[j] * ry1, d110 = GX[m] * rx1 + GZ[m] * rz + GY[m] * ry1;
        h = g00 >> 4 & 15;
        i = g10 >> 4 & 15;
        j = g01 >> 4 & 15;
        m = g11 >> 4 & 15;
        float d001 = GX[h] * rx + GZ[h] * rz1 + GY[h] * ry, d101 = GX[i] * rx1 + GZ[i] * rz1 + GY[i] * ry;
        float d011 = GX[j] * rx + GZ[j] * rz1 + GY[j] * ry1, d111 = GX[m] * rx1 + GZ[m] * rz1 + GY[m] * ry1;
        float e0 = d000 + ax * (d100 - d000), e1 = d010 + ax * (d110 - d010), e2 = d001 + ax * (d101 - d001), e3 = d011 + ax * (d111 - d011);
        float f0 = e0 + ay * (e1 - e0), f1 = e2 + ay * (e3 - e2);
        return f0 + az * (f1 - f0);
    }

    /** Adds the layer only at the marked heights of each column. */
    static void add(Layer l, Space s, float[] out, int height, int nx, int nz, int minX, int minZ, int stepX, int stepZ, int minY, int stepY, long[] wanted, int a, int b) {
        s.size(b);
        heights(s, l, minY, stepY, a, b);
        int[] pairs = l.tables.pairs, gradients = l.tables.gradients, floors = s.floorY;
        float[] relative = s.relativeY, alpha = s.alphaY;
        double xz = l.xzScale;
        float amplitude = l.amplitude;
        for (int ix = 0; ix < nx; ix++) {
            double x = GradientNoise.wrap((minX + ix * stepX) * xz) + l.offsetX;
            int floorX = Mth.floor(x);
            float rx = (float) (x - floorX), rx1 = rx - 1.0F;
            int both = pairs[floorX & 255], x0 = both & 255, x1 = both >> 8;
            float ax = rx * rx * rx * (rx * (rx * 6.0F - 15.0F) + 10.0F);
            for (int iz = 0; iz < nz; iz++) {
                long bits = wanted[ix * nz + iz];
                if (bits == 0) continue;
                double z = GradientNoise.wrap((minZ + iz * stepZ) * xz) + l.offsetZ;
                int floorZ = Mth.floor(z);
                float rz = (float) (z - floorZ), rz1 = rz - 1.0F;
                float az = rz * rz * rz * (rz * (rz * 6.0F - 15.0F) + 10.0F);
                int o = (ix * nz + iz) * height;
                for (; bits != 0; bits &= bits - 1) {
                    int k = Long.numberOfTrailingZeros(bits);
                    int floor = floors[k], p = pairs[x0 + floor & 255], q = pairs[x1 + floor & 255];
                    int g00 = gradients[p + floorZ & 255], g01 = gradients[(p >> 8) + floorZ & 255], g10 = gradients[q + floorZ & 255], g11 = gradients[(q >> 8) + floorZ & 255];
                    float ry = relative[k], ry1 = ry - 1.0F, ay = alpha[k];
                    int h = g00 & 15, i = g10 & 15, j = g01 & 15, m = g11 & 15;
                    float d000 = GX[h] * rx + GZ[h] * rz + GY[h] * ry;
                    float d100 = GX[i] * rx1 + GZ[i] * rz + GY[i] * ry;
                    float d010 = GX[j] * rx + GZ[j] * rz + GY[j] * ry1;
                    float d110 = GX[m] * rx1 + GZ[m] * rz + GY[m] * ry1;
                    float e0 = d000 + ax * (d100 - d000), e1 = d010 + ax * (d110 - d010);
                    float f0 = e0 + ay * (e1 - e0);
                    h = g00 >> 4;
                    i = g10 >> 4;
                    j = g01 >> 4;
                    m = g11 >> 4;
                    float d001 = GX[h & 15] * rx + GZ[h & 15] * rz1 + GY[h & 15] * ry;
                    float d101 = GX[i & 15] * rx1 + GZ[i & 15] * rz1 + GY[i & 15] * ry;
                    float d011 = GX[j & 15] * rx + GZ[j & 15] * rz1 + GY[j & 15] * ry1;
                    float d111 = GX[m & 15] * rx1 + GZ[m & 15] * rz1 + GY[m & 15] * ry1;
                    float e2 = d001 + ax * (d101 - d001), e3 = d011 + ax * (d111 - d011);
                    float f1 = e2 + ay * (e3 - e2);
                    out[o + k] = out[o + k] + amplitude * (f0 + az * (f1 - f0));
                }
            }
        }
    }

    private Perlin() {}
}
