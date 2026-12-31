package ee.vance.antimatter.mixin.wgaquifer;

import ee.vance.antimatter.worldgen.AquiferFast;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.util.RandomSource;
import org.apache.commons.lang3.mutable.MutableDouble;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * Aquifer substance per block (vanilla runs it for every air or cave block of every new chunk, about 15% of all
 * worldgen CPU). Same result by construction: the twelve aquifer centres around a block only change when the block
 * crosses an aquifer grid line, so they are looked up (and created in the location cache, in vanilla's order, with
 * vanilla's random draws) once per grid cell instead of once per block, with their coordinates unpacked. The nearest
 * three are then picked by the same comparisons in the same order, and everything after that is vanilla's own code
 * path (status cache, similarity, pressure, barrier noise), with the pressure holder reused instead of allocated.
 *
 * <p>Reached through {@link AquiferFast.Route} from the noise chunk's per block call ({@code NoiseChunkAquiferMixin}),
 * so nothing is allocated per block (a cancellable head hook here built a callback object for every block, 4 MB/s
 * while flying on a weak computer). Other callers (carvers) keep vanilla's method.
 */
@Mixin(Aquifer.NoiseBasedAquifer.class)
public abstract class NoiseBasedAquiferMixin implements AquiferFast.Fast {
    @Shadow @Final private static double FLOWING_UPDATE_SIMULARITY;
    @Shadow @Final private PositionalRandomFactory positionalRandomFactory;
    @Shadow @Final protected Aquifer.FluidStatus[] aquiferCache;
    @Shadow @Final protected long[] aquiferLocationCache;
    @Shadow @Final private Aquifer.FluidPicker globalFluidPicker;
    @Shadow protected boolean shouldScheduleFluidUpdate;
    @Shadow @Final private NoiseChunk noiseChunk;

    @Shadow protected abstract int getIndex(int gridX, int gridY, int gridZ);

    @Shadow
    private Aquifer.FluidStatus getAquiferStatus(long packedPos) {
        throw new AssertionError();
    }

    @Shadow
    private double calculatePressure(DensityFunction.FunctionContext context, MutableDouble substance, Aquifer.FluidStatus first, Aquifer.FluidStatus second) {
        throw new AssertionError();
    }

    @Shadow
    protected static double similarity(int firstDistance, int secondDistance) {
        throw new AssertionError();
    }

    @Unique private int antimatter$gx = Integer.MIN_VALUE;
    @Unique private int antimatter$gy;
    @Unique private int antimatter$gz;
    @Unique private final int[] antimatter$cx = new int[12];
    @Unique private final int[] antimatter$cy = new int[12];
    @Unique private final int[] antimatter$cz = new int[12];
    @Unique private final long[] antimatter$pos = new long[12];
    @Unique private final MutableDouble antimatter$pressure = new MutableDouble(Double.NaN);
    /** Sky bound (AquiferFast.skyFloor): unset, then the floor for this aquifer's picker; NO_SKY when unusable. */
    @Unique private int antimatter$floor = Integer.MIN_VALUE;
    /** The current grid cell's sky top, computed on first need (UNSET after the cell changes). */
    @Unique private int antimatter$top = Integer.MIN_VALUE;
    /** Sky bound answers since the last add to AquiferFast.SKY (batched like the block counter). */
    @Unique private int antimatter$sky;
    /** Sky tops by aquifer cell (AquiferFast.SKY_MEMO): the block walk leaves and re-enters the same cells. */
    @Unique private ee.vance.antimatter.worldgen.SkyMemo antimatter$memo;

    /** The sky top of the current cell (gx, gy, gz): remembered or computed and remembered. */
    @Unique
    private int antimatter$skyTop(int[] cx, int[] cz, int floor) {
        ee.vance.antimatter.worldgen.SkyMemo m = this.antimatter$memo;
        if (m == null) {
            m = this.antimatter$memo = new ee.vance.antimatter.worldgen.SkyMemo();
        }
        int gx = this.antimatter$gx, gy = this.antimatter$gy, gz = this.antimatter$gz;
        int top = m.get(gx, gy, gz);
        if (top == Integer.MIN_VALUE) {
            top = AquiferFast.skyTop(this.noiseChunk, cx, cz, floor);
            m.put(gx, gy, gz, top);
        }
        return top;
    }

    @Override
    public BlockState antimatter$compute(DensityFunction.FunctionContext context, double substance) {
        return antimatter$substance(context, substance);
    }

    @Unique
    private BlockState antimatter$substance(DensityFunction.FunctionContext context, double substance) {
        int i = context.blockX();
        int j = context.blockY();
        int k = context.blockZ();
        if (substance > 0.0) {
            this.shouldScheduleFluidUpdate = false;
            return null;
        }
        Aquifer.FluidStatus global = this.globalFluidPicker.computeFluid(i, j, k);
        if (global.at(j).is(Blocks.LAVA)) {
            this.shouldScheduleFluidUpdate = false;
            return Blocks.LAVA.defaultBlockState();
        }
        int l = Math.floorDiv(i - 5, 16);
        int i1 = Math.floorDiv(j + 1, 12);
        int j1 = Math.floorDiv(k - 5, 16);
        int[] cx = this.antimatter$cx;
        int[] cy = this.antimatter$cy;
        int[] cz = this.antimatter$cz;
        long[] pos = this.antimatter$pos;
        if (l != this.antimatter$gx || i1 != this.antimatter$gy || j1 != this.antimatter$gz) {
            int n = 0;
            for (int i3 = 0; i3 <= 1; i3++) {
                for (int j3 = -1; j3 <= 1; j3++) {
                    for (int k3 = 0; k3 <= 1; k3++) {
                        int l3 = l + i3;
                        int i4 = i1 + j3;
                        int j4 = j1 + k3;
                        int k4 = this.getIndex(l3, i4, j4);
                        long cached = this.aquiferLocationCache[k4];
                        long p;
                        if (cached != Long.MAX_VALUE) {
                            p = cached;
                        } else {
                            RandomSource r = this.positionalRandomFactory.at(l3, i4, j4);
                            p = BlockPos.asLong(l3 * 16 + r.nextInt(10), i4 * 12 + r.nextInt(9), j4 * 16 + r.nextInt(10));
                            this.aquiferLocationCache[k4] = p;
                        }
                        pos[n] = p;
                        cx[n] = BlockPos.getX(p);
                        cy[n] = BlockPos.getY(p);
                        cz[n] = BlockPos.getZ(p);
                        n++;
                    }
                }
            }
            this.antimatter$gx = l;
            this.antimatter$gy = i1;
            this.antimatter$gz = j1;
            this.antimatter$top = Integer.MIN_VALUE;
        }
        int floor = this.antimatter$floor;
        if (floor == Integer.MIN_VALUE) {
            floor = this.antimatter$floor = AquiferFast.skyFloor(this.globalFluidPicker);
        }
        if (j >= floor) {
            int top = this.antimatter$top;
            if (top == Integer.MIN_VALUE) {
                top = this.antimatter$top = antimatter$skyTop(cx, cz, floor);
            }
            if (j >= top) {
                // vanilla's answer here is air whichever centres are nearest (AquiferFast.skyFloor); the flag is only
                // read for blocks with a fluid
                this.shouldScheduleFluidUpdate = false;
                if (++this.antimatter$sky == AquiferFast.BATCH) {
                    this.antimatter$sky = 0;
                    AquiferFast.SKY.add(AquiferFast.BATCH);
                }
                return Blocks.AIR.defaultBlockState();
            }
        }
        int k1 = Integer.MAX_VALUE;
        int l1 = Integer.MAX_VALUE;
        int i2 = Integer.MAX_VALUE;
        long j2 = 0L;
        long k2 = 0L;
        long l2 = 0L;
        for (int n = 0; n < 12; n++) {
            int dx = cx[n] - i;
            int dy = cy[n] - j;
            int dz = cz[n] - k;
            int d = dx * dx + dy * dy + dz * dz;
            if (k1 >= d) {
                l2 = k2;
                k2 = j2;
                j2 = pos[n];
                i2 = l1;
                l1 = k1;
                k1 = d;
            } else if (l1 >= d) {
                l2 = k2;
                k2 = pos[n];
                i2 = l1;
                l1 = d;
            } else if (i2 >= d) {
                l2 = pos[n];
                i2 = d;
            }
        }
        Aquifer.FluidStatus fs1 = this.getAquiferStatus(j2);
        double d1 = similarity(k1, l1);
        BlockState blockstate = fs1.at(j);
        if (d1 <= 0.0) {
            this.shouldScheduleFluidUpdate = d1 >= FLOWING_UPDATE_SIMULARITY;
            return blockstate;
        } else if (blockstate.is(Blocks.WATER) && this.globalFluidPicker.computeFluid(i, j - 1, k).at(j - 1).is(Blocks.LAVA)) {
            this.shouldScheduleFluidUpdate = true;
            return blockstate;
        } else {
            MutableDouble md = this.antimatter$pressure;
            md.setValue(Double.NaN);
            Aquifer.FluidStatus fs2 = this.getAquiferStatus(k2);
            double d2 = d1 * this.calculatePressure(context, md, fs1, fs2);
            if (substance + d2 > 0.0) {
                this.shouldScheduleFluidUpdate = false;
                return null;
            }
            Aquifer.FluidStatus fs3 = this.getAquiferStatus(l2);
            double d0 = similarity(k1, i2);
            if (d0 > 0.0) {
                double d3 = d1 * d0 * this.calculatePressure(context, md, fs1, fs3);
                if (substance + d3 > 0.0) {
                    this.shouldScheduleFluidUpdate = false;
                    return null;
                }
            }
            double d4 = similarity(l1, i2);
            if (d4 > 0.0) {
                double d5 = d1 * d4 * this.calculatePressure(context, md, fs2, fs3);
                if (substance + d5 > 0.0) {
                    this.shouldScheduleFluidUpdate = false;
                    return null;
                }
            }
            this.shouldScheduleFluidUpdate = true;
            return blockstate;
        }
    }
}
