package rip.antimatter.worldgen.noise;

import java.util.Arrays;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

/**
 * A density function in a form that knows its bounds. Two questions are asked of it: between which numbers do your values lie at these heights (which
 * is cheap and never wrong, only sometimes too wide), and what are your values there. The second gives exactly the game's numbers, by the same
 * operations in the same order, and asks a part only where the bounds do not already settle what comes out.
 */
abstract class Node {
    static final float INFINITY = Float.POSITIVE_INFINITY;
    /** Bounds that hold everywhere, and how many layers of noise one value costs. */
    float always0 = -INFINITY, always1 = INFINITY;
    int id, cost;

    /**
     * Fills the bounds for the marked rows. In rows that are also marked in sign nobody asks for more once it is clear that the value is not above 0.
     */
    abstract void bounds(Grid g, long rows, long sign);

    /** Writes the values of the marked rows; what the others then hold means nothing. The bounds of these rows were asked before. */
    abstract void eval(Grid g, long rows, float[] out);

    final float low(Grid g, int row) {
        return g.low[this.id * 64 + row];
    }

    final float high(Grid g, int row) {
        return g.high[this.id * 64 + row];
    }

    final void set(Grid g, int row, float low, float high) {
        if (!(low <= high)) {   // also when one of them is not a number
            low = -INFINITY;
            high = INFINITY;
        }
        g.low[this.id * 64 + row] = low;
        g.high[this.id * 64 + row] = high;
    }

    final void setAll(Grid g, long rows, float low, float high) {
        for (; rows != 0; rows &= rows - 1) this.set(g, Long.numberOfTrailingZeros(rows), low, high);
    }

    static long all(int rows) {
        return rows >= 64 ? -1L : (1L << rows) - 1;
    }

    /** Copies the marked rows of a into out. */
    static void copyRows(Grid g, long rows, float[] a, float[] out) {
        if (g.kind == Grid.CELL || rows == all(g.height)) {
            System.arraycopy(a, 0, out, 0, g.size);
            return;
        }
        while (rows != 0) {
            int from = Long.numberOfTrailingZeros(rows), n = Long.numberOfTrailingZeros(~(rows >>> from));
            for (int c = 0, o = from; c < g.columns; c++, o += g.height) System.arraycopy(a, o, out, o, n);
            rows = from + n >= 64 ? 0 : rows & -1L << from + n;
        }
    }

    /** The largest value per row (smallest: with the sign turned). */
    static void largest(Grid g, float[] a, float[] out, boolean smallest) {
        int h = g.height;
        Arrays.fill(out, 0, h, smallest ? INFINITY : -INFINITY);
        for (int c = 0; c < g.columns; c++) {
            int o = c * h;
            if (smallest) for (int k = 0; k < h; k++) out[k] = Math.min(out[k], a[o + k]);
            else for (int k = 0; k < h; k++) out[k] = Math.max(out[k], a[o + k]);
        }
    }

    // ------------------------------------------------------------------ values without parts

    static final class Constant extends Node {
        final float value;

        Constant(float value) {
            this.value = this.always0 = this.always1 = value;
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            this.setAll(g, rows, this.value, this.value);
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            Arrays.fill(out, 0, g.size, this.value);
        }
    }

    /** A function of the height alone: worked out once for the world. */
    static final class Height extends Node {
        final int minY;
        final float[] values;

        Height(DensitySampler sampler, int minY, int height) {
            this.minY = minY;
            DensityBuffer b = DensityBuffer.createUnpooled(height + 1);
            sampler.sampleVolume(SamplerContext.EMPTY_UNCACHED, b, new DensityVolume(1, height + 1, 1, 0, minY, 0));
            this.values = b.values;
            this.always0 = INFINITY;
            this.always1 = -INFINITY;
            for (float v : this.values) {
                this.always0 = Math.min(this.always0, v);
                this.always1 = Math.max(this.always1, v);
            }
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            float[] v = this.values;
            for (int first = g.minY - this.minY; rows != 0; rows &= rows - 1) {
                int k = Long.numberOfTrailingZeros(rows);
                if (g.kind == Grid.COARSE) {
                    float a = v[first + k * g.stepY];
                    this.set(g, k, a, a);
                    continue;
                }
                float low = INFINITY, high = -INFINITY;
                for (int i = first + (g.kind == Grid.LAYERS ? k * g.stepY : 0), end = i + g.frame.plan.cellY; i < end; i++) {
                    low = Math.min(low, v[i]);
                    high = Math.max(high, v[i]);
                }
                this.set(g, k, low, high);
            }
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            int h = g.height, step = g.kind == Grid.COARSE ? g.stepY : 1;
            for (int k = 0, i = g.minY - this.minY; k < h; k++, i += step) out[k] = this.values[i];
            for (int c = 1; c < g.columns; c++) System.arraycopy(out, 0, out, c * h, h);
        }
    }

    /** A function without a height (climate, the shape of the land): the game's own sampler, asked once per chunk with the volume the game asks with. */
    static final class Flat extends Node {
        final DensitySampler sampler;
        final boolean onBlocks, sometimes;

        Flat(DensitySampler sampler, boolean onBlocks, boolean sometimes) {
            this.sampler = sampler;
            this.onBlocks = onBlocks;
            this.sometimes = sometimes;
        }

        float[] values(Frame f) {
            float[] v = f.flat[this.id];
            if (f.flatDone[this.id]) return v;
            int nx = this.onBlocks ? f.sizeX : f.coarse.nx, nz = this.onBlocks ? f.sizeZ : f.coarse.nz, n = nx * nz;
            if (v == null || v.length < n + 2) f.flat[this.id] = v = new float[n + 2];
            DensityVolume volume = this.onBlocks ? new DensityVolume(nx, 1, nz, f.minX, 0, f.minZ, 1, 1, 1)
                : new DensityVolume(nx, 1, nz, f.coarse.minX, 0, f.coarse.minZ, f.plan.cellX, f.plan.cellY, f.plan.cellZ);
            DensityBuffer buffer = n == f.flatBuffer.size() ? f.flatBuffer : DensityBuffer.createUnpooled(n);
            this.sampler.sampleVolume(this.sometimes ? f.own() : f.context, buffer, volume);
            // In 26.3 the game advances X before Z. The evaluator groups columns by X.
            for (int x = 0; x < nx; x++) for (int z = 0; z < nz; z++)
                v[x * nz + z] = buffer.values[volume.indexUnchecked(x, 0, z)];
            float low = INFINITY, high = -INFINITY;
            for (int i = 0; i < n; i++) {
                low = Math.min(low, v[i]);
                high = Math.max(high, v[i]);
            }
            v[n] = low;
            v[n + 1] = high;
            f.flatDone[this.id] = true;
            return v;
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            float[] v = this.values(g.frame);
            int n = this.onBlocks ? g.frame.sizeX * g.frame.sizeZ : g.columns;
            this.setAll(g, rows, v[n], v[n + 1]);
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            float[] v = this.values(g.frame);
            int h = g.height;
            if (g.kind == Grid.CELL) {
                for (int x = 0; x < g.nx; x++) for (int z = 0; z < g.nz; z++) {
                    int o = (x * g.nz + z) * h;
                    Arrays.fill(out, o, o + h, v[(g.cellX * g.nx + x) * g.frame.sizeZ + g.cellZ * g.nz + z]);
                }
            } else for (int c = 0; c < g.columns; c++) Arrays.fill(out, c * h, c * h + h, v[c]);
        }
    }

    /** Noise with a height. */
    static final class Noise extends Node {
        final Perlin.Layer[] layers;

        Noise(Perlin.Layer[] layers) {
            this.layers = layers;
            this.cost = layers.length;
            this.always1 = Perlin.limit(layers);
            this.always0 = -this.always1;
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            this.setAll(g, rows, this.always0, this.always1);
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            if (g.kind == Grid.COARSE) add(g, this.layers, rows, out);
            else fromBlocks(this, g, out);
        }

        static void add(Grid g, Perlin.Layer[] layers, long rows, float[] out) {
            Arrays.fill(out, 0, g.size, 0.0F);
            while (rows != 0) {
                int a = Long.numberOfTrailingZeros(rows), b = a + Long.numberOfTrailingZeros(~(rows >>> a));
                for (; b < 64; ) {   // a gap of one or two heights costs less than starting again
                    long rest = rows & -1L << b;
                    int next = Long.numberOfTrailingZeros(rest);
                    if (rest == 0 || next - b > 2) break;
                    b = next + Long.numberOfTrailingZeros(~(rows >>> next));
                }
                for (Perlin.Layer l : layers) Perlin.add(l, g.frame.space, out, 0, g.height, g.nx, g.nz, g.minX, g.minZ, g.stepX, g.stepZ, g.minY, g.stepY, a, b);
                rows = b >= 64 ? 0 : rows & -1L << b;
            }
        }

        /** Noise asked at every block (no interpolation): the part of the chunk that can hold land, once. */
        static void fromBlocks(Node n, Grid g, float[] out) {
            Frame f = g.frame;
            int h = f.layers * f.plan.cellY;
            float[] v = f.blocks[n.id];
            if (f.blocksDone[n.id] == 0) {
                int size = f.sizeX * f.sizeZ * h;
                if (v == null || v.length < size) f.blocks[n.id] = v = new float[size];
                Arrays.fill(v, 0, size, 0.0F);
                for (Perlin.Layer l : ((Noise) n).layers) Perlin.add(l, f.space, v, 0, h, f.sizeX, f.sizeZ, f.minX, f.minZ, 1, 1, f.minY, 1, 0, h);
                f.blocksDone[n.id] = 1;
            }
            for (int x = 0; x < g.nx; x++) for (int z = 0; z < g.nz; z++)
                System.arraycopy(v, ((g.cellX * g.nx + x) * f.sizeZ + g.cellZ * g.nz + z) * h + g.layer * g.height, out, (x * g.nz + z) * g.height, g.height);
        }
    }

    /** The land's old blended noise: a choice between two noises, made by a third. Of the two only the one that counts is worked out at each point. */
    static final class Blended extends Node {
        final Perlin.Layer[] first, second, choice;

        Blended(Perlin.Layer[] first, Perlin.Layer[] second, Perlin.Layer[] choice) {
            this.first = first;
            this.second = second;
            this.choice = choice;
            this.cost = first.length + choice.length;
            this.always1 = Math.max(Perlin.limit(first), Perlin.limit(second)) * 1.00001F;
            this.always0 = -this.always1;
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            this.setAll(g, rows, this.always0, this.always1);
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            int h = g.height, n = g.size;
            float[] c = g.take(), b = g.take();
            Noise.add(g, this.choice, rows, c);
            for (int i = 0; i < n; i++) c[i] = Math.min(1.0F, Math.max(c[i] + 0.5F, 0.0F));
            long[] want0 = g.frame.wanted0, want1 = g.frame.wanted1;
            for (int column = 0; column < g.columns; column++) {
                long w0 = 0, w1 = 0;
                int o = column * h;
                for (long r = rows; r != 0; r &= r - 1) {
                    int k = Long.numberOfTrailingZeros(r);
                    float v = c[o + k];
                    if (v != 1.0F) w0 |= 1L << k;
                    if (v != 0.0F) w1 |= 1L << k;
                }
                want0[column] = w0;
                want1[column] = w1;
            }
            int from = Long.numberOfTrailingZeros(rows), to = 64 - Long.numberOfLeadingZeros(rows);
            Arrays.fill(out, 0, n, 0.0F);
            Arrays.fill(b, 0, n, 0.0F);
            for (Perlin.Layer l : this.first) Perlin.add(l, g.frame.space, out, h, g.nx, g.nz, g.minX, g.minZ, g.stepX, g.stepZ, g.minY, g.stepY, want0, from, to);
            for (Perlin.Layer l : this.second) Perlin.add(l, g.frame.space, b, h, g.nx, g.nz, g.minX, g.minZ, g.stepX, g.stepZ, g.minY, g.stepY, want1, from, to);
            for (int i = 0; i < n; i++) {
                float v = c[i];
                if (v == 1.0F) out[i] = b[i];
                else if (v != 0.0F) out[i] = out[i] + v * (b[i] - out[i]);
            }
            g.back(2);
        }
    }

    /** Any other function of the game's that has a height: its own sampler, on the coarse points. */
    static final class Other extends Node {
        final DensitySampler sampler;

        Other(DensitySampler sampler) {
            this.sampler = sampler;
            this.cost = 40;
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            this.setAll(g, rows, -INFINITY, INFINITY);
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            DensityBuffer b = DensityBuffer.createUnpooled(g.size);
            DensityVolume v = new DensityVolume(g.nx, g.height, g.nz, g.minX, g.minY, g.minZ, g.stepX, g.stepY, g.stepZ);
            this.sampler.sampleVolume(g.frame.own(), b, v);
            for (int x = 0; x < g.nx; x++) for (int z = 0; z < g.nz; z++)
                System.arraycopy(b.values, v.indexUnchecked(x, 0, z), out, (x * g.nz + z) * g.height, g.height);
        }
    }

    /**
     * What buildings do to the land around them: asked once per chunk, for the heights their box reaches. The box is much wider than what a building
     * really changes, so the bounds of a cell are read from the values.
     */
    static final class Beard extends Node {
        @Override
        void bounds(Grid g, long rows, long sign) {
            Frame f = g.frame;
            var box = f.beard == null ? null : f.beard.affectedBox;
            for (; rows != 0; rows &= rows - 1) {
                int k = Long.numberOfTrailingZeros(rows);
                boolean cells = g.kind == Grid.CELLS;
                int x = f.minX, z = f.minZ, w = f.sizeX, d = f.sizeZ, y = g.minY;
                if (cells) {
                    x += k / g.deep * g.nx;
                    z += k % g.deep * g.nz;
                    w = g.nx;
                    d = g.nz;
                } else y += k * g.stepY;
                if (box == null || !box.intersects(x, y, z, x + w - 1, y + f.plan.cellY - 1, z + d - 1)) this.set(g, k, 0.0F, 0.0F);
                else if (!cells) this.set(g, k, -INFINITY, INFINITY);
                else {
                    float[] v = f.beardValues();
                    float low = INFINITY, high = -INFINITY;
                    for (int bx = 0; bx < w; bx++) for (int bz = 0; bz < d; bz++) for (int i = f.beardAt(x - f.minX + bx, y, z - f.minZ + bz), end = i + f.plan.cellY; i < end; i++) {
                        low = Math.min(low, v[i]);
                        high = Math.max(high, v[i]);
                    }
                    this.set(g, k, low, high);
                }
            }
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            Frame f = g.frame;
            int k = Long.numberOfTrailingZeros(rows);
            if (this.low(g, k) == 0.0F && this.high(g, k) == 0.0F) {
                Arrays.fill(out, 0, g.size, 0.0F);
                return;
            }
            float[] v = f.beardValues();
            for (int x = 0; x < g.nx; x++) for (int z = 0; z < g.nz; z++)
                System.arraycopy(v, f.beardAt(g.cellX * g.nx + x, g.minY, g.cellZ * g.nz + z), out, (x * g.nz + z) * g.height, g.height);
        }
    }

    // ------------------------------------------------------------------ values that are kept

    /** A part that is asked more than once: its bounds and values are kept. */
    static class Shared extends Node {
        final Node input;

        Shared(Node input) {
            this.input = input;
            this.always0 = input.always0;
            this.always1 = input.always1;
            this.cost = input.cost;
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            long missing = rows & ~g.bounded[this.id];
            if (missing == 0) return;
            this.input.bounds(g, missing, 0);
            g.bounded[this.id] |= missing;
            for (long r = missing; r != 0; r &= r - 1) {
                int k = Long.numberOfTrailingZeros(r);
                this.set(g, k, this.input.low(g, k), this.input.high(g, k));
            }
        }

        float[] values(Grid g, long rows) {
            float[] store = g.store(this.id);
            long done = g.done[this.id], missing = rows & ~done;
            if (missing != 0) {
                if (done == 0) this.input.eval(g, missing, store);
                else {
                    float[] t = g.take();
                    this.input.eval(g, missing, t);
                    copyRows(g, missing, t, store);
                    g.back(1);
                }
                g.done[this.id] = done | missing;
            }
            return store;
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            System.arraycopy(this.values(g, rows), 0, out, 0, g.size);
        }
    }

    /** The step from the coarse points to blocks: linear along x, then z, then y. */
    static final class Upscale extends Node {
        final Shared input;
        final int cellX, cellY, cellZ;
        final float[] nearX, farX, nearZ, farZ;
        final float inverseY;

        Upscale(Shared input, int cellX, int cellY, int cellZ) {
            this.input = input;
            this.cellX = cellX;
            this.cellY = cellY;
            this.cellZ = cellZ;
            this.farX = new float[cellX];
            this.nearX = new float[cellX];
            this.farZ = new float[cellZ];
            this.nearZ = new float[cellZ];
            for (int i = 0; i < cellX; i++) this.nearX[i] = 1.0F - (this.farX[i] = (float) i / cellX);
            for (int i = 0; i < cellZ; i++) this.nearZ[i] = 1.0F - (this.farZ[i] = (float) i / cellZ);
            this.inverseY = 1.0F / cellY;
            this.cost = input.cost;
            this.always0 = this.floor(input.always0, input.always1);
            this.always1 = this.ceiling(input.always0, input.always1);
        }

        /**
         * What the interpolation can make of corner values between low and high. The arithmetic can go past the outermost corner by a few roundings,
         * but never to the other side of zero: along y it is v0 + (v1 - v0) / n * y with y below n, which leaves at least about v0 / n.
         */
        float floor(float low, float high) {
            float out = low - 2.0E-6F * Math.max(Math.abs(low), Math.abs(high));
            return low > 0 ? Math.max(out, low / (2 * this.cellY)) : out;
        }

        float ceiling(float low, float high) {
            float out = high + 2.0E-6F * Math.max(Math.abs(low), Math.abs(high));
            return high <= 0 ? Math.min(out, high / (2 * this.cellY)) : out;
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            Frame f = g.frame;
            Grid c = f.coarse;
            if (g.kind == Grid.LAYERS) {
                float[] low, high;
                int from = 0;
                if (g.guess) {
                    this.input.bounds(c, rows | rows << 1, 0);
                    low = c.low;
                    high = c.high;
                    from = this.input.id * 64;
                } else {
                    this.input.bounds(c, rows | rows << 1, 0);
                    float[] v = this.input.values(c, rows | rows << 1);
                    largest(c, v, low = f.rowLow, true);
                    largest(c, v, high = f.rowHigh, false);
                }
                for (; rows != 0; rows &= rows - 1) {
                    int k = Long.numberOfTrailingZeros(rows), i = from + k;
                    float a = Math.min(low[i], low[i + 1]), b = Math.max(high[i], high[i + 1]);
                    this.set(g, k, this.floor(a, b), this.ceiling(a, b));
                }
                return;
            }
            float[] v = this.corners(g);
            int h = c.height, x = c.nx > 1 ? c.nz * h : 0, z = c.nz > 1 ? h : 0;
            for (; rows != 0; rows &= rows - 1) {
                int k = Long.numberOfTrailingZeros(rows), a = (k / g.deep * c.nz + k % g.deep) * h + g.layer;
                float v0 = v[a], v1 = v[a + 1], v2 = v[a + z], v3 = v[a + z + 1], v4 = v[a + x], v5 = v[a + x + 1], v6 = v[a + x + z], v7 = v[a + x + z + 1];
                float low = Math.min(Math.min(Math.min(v0, v1), Math.min(v2, v3)), Math.min(Math.min(v4, v5), Math.min(v6, v7)));
                float high = Math.max(Math.max(Math.max(v0, v1), Math.max(v2, v3)), Math.max(Math.max(v4, v5), Math.max(v6, v7)));
                this.set(g, k, this.floor(low, high), this.ceiling(low, high));
            }
        }

        private float[] corners(Grid g) {
            Grid c = g.frame.coarse;
            long need = 3L << g.layer;
            if ((c.done[this.input.id] & need) == need) return c.shared[this.input.id];
            this.input.bounds(c, need, 0);
            return this.input.values(c, need);
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            Frame f = g.frame;
            Grid c = f.coarse;
            float[] v = this.corners(g);
            int h = c.height, a = (g.cellX * c.nz + g.cellZ) * h + g.layer, far = c.nx > 1 ? c.nz * h : 0, side = c.nz > 1 ? h : 0, n = g.height, o = 0;
            float inverse = this.inverseY;
            for (int x = 0; x < g.nx; x++) {
                float x0 = this.nearX[f.inX + x], x1 = this.farX[f.inX + x];
                float s00 = x0 * v[a] + x1 * v[a + far], s01 = x0 * v[a + 1] + x1 * v[a + far + 1];
                float s10 = x0 * v[a + side] + x1 * v[a + side + far], s11 = x0 * v[a + side + 1] + x1 * v[a + side + far + 1];
                for (int z = 0; z < g.nz; z++) {
                    float z0 = this.nearZ[f.inZ + z], z1 = this.farZ[f.inZ + z];
                    float v0 = z0 * s00 + z1 * s10, v1 = z0 * s01 + z1 * s11, step = (v1 - v0) * inverse;
                    for (int y = 0; y < n; y++) out[o + y] = v0 + step * y;
                    o += n;
                }
            }
        }
    }
}
