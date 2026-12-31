package ee.vance.antimatter.worldgen.noise;

import java.util.Arrays;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;

/** Everything one run of a plan needs: the three grids, the values that do not depend on the height, working space. Used by one thread at a time. */
final class Frame {
    final Plan plan;
    final Grid coarse, layersGrid, cells, cell;
    final Perlin.Space space = new Perlin.Space();
    /** Values of the functions without a height, on the coarse points and on the blocks. */
    final float[][] flat;
    final boolean[] flatDone;
    final DensityBuffer flatBuffer;
    final float[] rowLow = new float[65], rowHigh = new float[65];
    final long[] wanted0 = new long[1024], wanted1 = new long[1024];
    /** Block noise that is not interpolated (rare, data packs only): the whole chunk at once. */
    final float[][] blocks;
    final long[] blocksDone;
    SamplerContext context;
    /** For what the game would only have asked in a branch that may not be taken: its caches must not see it. */
    SamplerContext own;
    Beardifier beard;
    /** The chunk (16 x 16 columns) or one column, and the part of its height that is worked on. */
    int minX, minZ, minY, sizeX, sizeZ, layers;
    /** Where a single column lies in its cell (0 for chunks). */
    int inX, inZ;

    Frame(Plan plan) {
        this.plan = plan;
        this.coarse = new Grid(Grid.COARSE, plan.nodes, plan.maxCoarse(), null);
        this.layersGrid = new Grid(Grid.LAYERS, plan.nodes, 0, null);
        this.cells = new Grid(Grid.CELLS, plan.nodes, 0, null);
        this.cell = new Grid(Grid.CELL, plan.nodes, plan.cellX * plan.cellY * plan.cellZ, this.cells);
        this.coarse.frame = this.layersGrid.frame = this.cells.frame = this.cell.frame = this;
        this.flat = new float[plan.nodes][];
        this.flatDone = new boolean[plan.nodes];
        this.flatBuffer = DensityBuffer.createUnpooled(256);
        this.blocks = new float[plan.nodes][];
        this.blocksDone = new long[plan.nodes];
    }

    SamplerContext own() {
        if (this.own == null) {
            this.own = SamplerContext.builder().setUserFields(this.context.userFields).enableCaches().build();
        }
        return this.own;
    }

    private float[] beardValues;
    private boolean beardDone;
    private int beardFrom, beardHeight;

    /** The values of the buildings' box in this part of the chunk, whole layers of cells. */
    float[] beardValues() {
        if (this.beardDone) return this.beardValues;
        var box = this.beard.affectedBox;
        int step = this.plan.cellY, end = this.minY + this.layers * step;
        this.beardFrom = Math.max(this.minY, this.minY + Math.floorDiv(box.minY() - this.minY, step) * step);
        this.beardHeight = Math.min(end, this.minY + (Math.floorDiv(box.maxY() - this.minY, step) + 1) * step) - this.beardFrom;
        DensityVolume v = new DensityVolume(this.sizeX, this.beardHeight, this.sizeZ, this.minX, this.beardFrom, this.minZ);
        ScopedDensityBuffer b = this.context.acquireBuffer(v);
        try {
            this.beard.sampleVolume(this.context, b, v);
            if (this.beardValues == null || this.beardValues.length < v.size()) this.beardValues = new float[v.size()];
            System.arraycopy(b.asArrayUnsafe(), 0, this.beardValues, 0, v.size());
        } finally {
            b.close();
        }
        this.beardDone = true;
        return this.beardValues;
    }

    /** Where the column at x, z (in the chunk) has the block at height y. */
    int beardAt(int x, int y, int z) {
        return (x * this.sizeZ + z) * this.beardHeight + y - this.beardFrom;
    }

    /** A new part of the height begins. */
    void forgetPart() {
        Arrays.fill(this.blocksDone, 0);
        this.beardDone = false;
    }

    void forgetAll() {
        this.beardDone = false;
        Arrays.fill(this.flatDone, false);
        Arrays.fill(this.blocksDone, 0);
        this.context = this.own = null;
        this.beard = null;
    }
}
