package rip.antimatter.mixin.wgaquifer;

import rip.antimatter.worldgen.AquiferFast;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.apache.commons.lang3.mutable.MutableDouble;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** The aquifer's search with its centres kept per cell and column, see {@link AquiferFast}. */
@Mixin(Aquifer.NoiseBasedAquifer.class)
public abstract class NoiseBasedAquiferMixin implements AquiferFast.Fast {
    @Shadow @Final private PositionalRandomFactory positionalRandomFactory;
    @Shadow @Final private long[] aquiferLocationCache;
    @Shadow @Final private Aquifer.FluidPicker globalFluidPicker;
    @Shadow private boolean shouldScheduleFluidUpdate;
    @Shadow @Final private int skipSamplingAboveY;

    @Shadow
    private int getIndex(int gridX, int gridY, int gridZ) {
        throw new AssertionError();
    }

    @Shadow
    private Aquifer.FluidStatus getAquiferStatus(int index) {
        throw new AssertionError();
    }

    @Shadow
    private double calculatePressure(DensityFunction.FunctionContext context, MutableDouble barrierNoiseValue, Aquifer.FluidStatus first, Aquifer.FluidStatus second) {
        throw new AssertionError();
    }

    @Shadow
    private static double similarity(int distanceSqr1, int distanceSqr2) {
        throw new AssertionError();
    }

    /** The column and the row of cells the twelve centres below belong to; a row is 12 blocks high and starts at row * 12 - 1. */
    @Unique private int antimatter$x = Integer.MIN_VALUE;
    @Unique private int antimatter$z;
    @Unique private int antimatter$from = Integer.MIN_VALUE;
    /** The twelve centres in the game's order: place in its caches, height, and distance within the column * 16 + 15 - order. */
    @Unique private final int[] antimatter$at = new int[12];
    @Unique private final int[] antimatter$y = new int[12];
    @Unique private final int[] antimatter$near = new int[12];
    @Unique private final MutableDouble antimatter$barrier = new MutableDouble(Double.NaN);

    @Unique
    private void antimatter$cell(int blockX, int blockY, int blockZ) {
        int gridX = blockX - 5 >> 4, gridZ = blockZ - 5 >> 4, gridY = Math.floorDiv(blockY + 1, 12), n = 0;
        for (int x = gridX; x <= gridX + 1; x++) {
            for (int y = gridY - 1; y <= gridY + 1; y++) {
                for (int z = gridZ; z <= gridZ + 1; z++) {
                    int index = this.getIndex(x, y, z);
                    long at = this.aquiferLocationCache[index];
                    if (at == Long.MAX_VALUE) {
                        RandomSource random = this.positionalRandomFactory.at(x, y, z);
                        at = BlockPos.asLong((x << 4) + random.nextInt(10), y * 12 + random.nextInt(9), (z << 4) + random.nextInt(10));
                        this.aquiferLocationCache[index] = at;
                    }
                    int dx = BlockPos.getX(at) - blockX, dz = BlockPos.getZ(at) - blockZ;
                    this.antimatter$at[n] = index;
                    this.antimatter$y[n] = BlockPos.getY(at);
                    this.antimatter$near[n] = (dx * dx + dz * dz << 4) + 15 - n;
                    n++;
                }
            }
        }
        this.antimatter$x = blockX;
        this.antimatter$z = blockZ;
        this.antimatter$from = gridY * 12 - 1;
    }

    /**
     * An open block (density not above 0) at or below the height where the game stops searching, where the world's own
     * fluid is not lava.
     *
     * <p>The game keeps the four nearest centres and lets a later one win a tie. Distance * 16 + 15 - order puts them in
     * exactly that order without a tie, and the low four bits say which centre it was.
     */
    @Unique
    private BlockState antimatter$open(DensityFunction.FunctionContext context, int blockX, int blockY, int blockZ, double density) {
        if (blockX != this.antimatter$x || blockZ != this.antimatter$z || blockY < this.antimatter$from || blockY >= this.antimatter$from + 12) {
            this.antimatter$cell(blockX, blockY, blockZ);
        }
        int[] near = this.antimatter$near, high = this.antimatter$y, at = this.antimatter$at;
        int first = Integer.MAX_VALUE, second = Integer.MAX_VALUE;
        for (int n = 0; n < 12; n++) {
            int dy = high[n] - blockY;
            int key = near[n] + (dy * dy << 4);
            second = Math.min(second, Math.max(first, key));
            first = Math.min(first, key);
        }
        int d1 = first >> 4, d2 = second >> 4, apart = d2 - d1;
        Aquifer.FluidStatus status1 = this.getAquiferStatus(at[15 - (first & 15)]);
        BlockState state = status1.at(blockY);
        if (apart >= 25) {   // similarity 0 or less; the flowing limit is the similarity of 10 * 10 and 12 * 12, 44 apart
            this.shouldScheduleFluidUpdate = apart <= 44 && !status1.equals(this.getAquiferStatus(at[15 - (second & 15)]));
            return state;
        }
        if (state.is(Blocks.WATER) && this.globalFluidPicker.computeFluid(blockX, blockY - 1, blockZ).at(blockY - 1).is(Blocks.LAVA)) {
            this.shouldScheduleFluidUpdate = true;
            return state;
        }
        MutableDouble barrier = this.antimatter$barrier;
        barrier.setValue(Double.NaN);
        double similarity12 = similarity(d1, d2);
        Aquifer.FluidStatus status2 = this.getAquiferStatus(at[15 - (second & 15)]);
        if (density + similarity12 * this.calculatePressure(context, barrier, status1, status2) > 0.0) {
            this.shouldScheduleFluidUpdate = false;
            return null;
        }
        int third = Integer.MAX_VALUE, fourth = Integer.MAX_VALUE;
        for (int n = 0; n < 12; n++) {
            int dy = high[n] - blockY;
            int key = near[n] + (dy * dy << 4);
            if (key > second) {
                fourth = Math.min(fourth, Math.max(third, key));
                third = Math.min(third, key);
            }
        }
        int d3 = third >> 4;
        Aquifer.FluidStatus status3 = this.getAquiferStatus(at[15 - (third & 15)]);
        double similarity13 = similarity(d1, d3);
        if (similarity13 > 0.0 && density + similarity12 * similarity13 * this.calculatePressure(context, barrier, status1, status3) > 0.0) {
            this.shouldScheduleFluidUpdate = false;
            return null;
        }
        double similarity23 = similarity(d2, d3);
        if (similarity23 > 0.0 && density + similarity12 * similarity23 * this.calculatePressure(context, barrier, status2, status3) > 0.0) {
            this.shouldScheduleFluidUpdate = false;
            return null;
        }
        this.shouldScheduleFluidUpdate = !status1.equals(status2)
                || d3 - d2 <= 44 && !status2.equals(status3)
                || d3 - d1 <= 44 && !status1.equals(status3)
                || d3 - d1 <= 44 && (fourth >> 4) - d1 <= 44 && !status1.equals(this.getAquiferStatus(at[15 - (fourth & 15)]));
        return state;
    }

    @Override
    public BlockState antimatter$compute(DensityFunction.FunctionContext context, double density) {
        int blockX = context.blockX(), blockY = context.blockY(), blockZ = context.blockZ();
        this.shouldScheduleFluidUpdate = false;
        if (density > 0.0) {
            return null;
        }
        BlockState global = this.globalFluidPicker.computeFluid(blockX, blockY, blockZ).at(blockY);
        if (blockY > this.skipSamplingAboveY) {
            return global;
        }
        return global.is(Blocks.LAVA) ? Blocks.LAVA.defaultBlockState() : this.antimatter$open(context, blockX, blockY, blockZ, density);
    }
}
