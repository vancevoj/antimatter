package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.sim.ForeignMixins;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;

import java.util.Set;
import java.util.concurrent.atomic.LongAdder;

import net.minecraft.world.level.levelgen.NoiseChunk;

/**
 * Switch and counters for the aquifer fast path (mixins wgaquifer.NoiseBasedAquiferMixin and NoiseChunkAquiferMixin).
 */
public final class AquiferFast {
    /** NoiseChunk's preliminary surface without a new object per call (NoiseChunkAquiferMixin). */
    public interface Surface {
        int antimatter$preliminary(int x, int z);
    }

    /** The fast substance of a vanilla noise aquifer (NoiseBasedAquiferMixin): vanilla's result for the same state. */
    public interface Fast {
        BlockState antimatter$compute(DensityFunction.FunctionContext context, double substance);
    }

    /**
     * The noise chunk's per block aquifer call goes through this (one per noise chunk, made with it): the fast path
     * while the feature is on, vanilla's own method otherwise and after any failure. Nothing allocated per block.
     */
    public static final class Route implements Aquifer {
        private final Aquifer real;
        private final Fast fast;
        /** Blocks answered by the fast path since the last add to {@link #CALLS} (one noise chunk, one thread at a time). */
        private int calls;

        public Route(Aquifer real) {
            this.real = real;
            this.fast = (Fast) real;
        }

        public Aquifer real() {
            return real;
        }

        @Override
        public BlockState computeSubstance(DensityFunction.FunctionContext context, double substance) {
            if (active()) {
                try {
                    BlockState s = fast.antimatter$compute(context, substance);
                    if (++calls == BATCH) {
                        calls = 0;
                        CALLS.add(BATCH);
                    }
                    return s;
                } catch (Throwable t) {
                    // nothing observable changed: the location cache holds what vanilla would store, and vanilla
                    // sets the update flag again on its own path
                    Guard.fail(Feature.WORLDGEN_AQUIFER, t);
                }
            }
            return real.computeSubstance(context, substance);
        }

        @Override
        public boolean shouldScheduleFluidUpdate() {
            return real.shouldScheduleFluidUpdate();
        }
    }

    /**
     * The block counters are added in batches of this many: a shared counter add per block cost about 3% of the noise
     * step on a 14 thread laptop (each worker thread hits the same counter cells millions of times per second). The
     * counts are diagnostics only; up to one batch per noise chunk stays uncounted.
     */
    public static final int BATCH = 4096;
    public static final LongAdder CALLS = new LongAdder();
    /** Blocks the sky bound answered with air without the nearest centre search (see {@link #skyFloor}). */
    public static final LongAdder SKY = new LongAdder();
    private static volatile boolean checked;
    private static volatile int skyState; // 0 unchecked, 1 usable, -1 stepped aside
    /** The lower edge of the sky bound for a fluid picker that is not vanilla's: never. */
    public static final int NO_SKY = Integer.MAX_VALUE;

    /**
     * The lowest block height at which the sky bound may answer for an aquifer with this global fluid picker, or
     * {@link #NO_SKY}. Only vanilla's own picker qualifies ({@code NoiseBasedChunkGenerator.createFluidPicker}: lava
     * status below min(-54, sea level), the sea level water status everywhere else), with nothing from another mod on
     * the aquifer's status code or on that picker. The answer is the higher of its two fluid levels plus 5.
     *
     * <p>Why air is exact above {@code max(this floor, highest preliminary surface of the twelve candidate centres + 5)}:
     * vanilla's computeFluid gives a centre either a global status (a level at most this floor - 5), or a level from
     * computeSurfaceLevel, which is the global level, a randomized level capped by the minimum preliminary surface of
     * its sampled columns (the centre's own column is the first of them), or far below the world; a centre whose own
     * column has no surface (Integer.MAX_VALUE) returns the global status at once. So every candidate's fluid level L
     * is at most that bound - 5, every status reads air at the block, the global picker reads air there too, and each
     * pressure between two of the three nearest centres is 2 * d10 with d10 below -2 (the block is at least 5 blocks
     * above the higher of the two levels), never the barrier noise, so the block's own non-positive density can never
     * turn solid. Vanilla's result is then air whichever three centres are nearest. Nothing vanilla caches changes
     * its values: the skipped statuses and centres are computed on demand later from the same positions and noise.
     */
    public static int skyFloor(Aquifer.FluidPicker picker) {
        if (picker == null) {
            return NO_SKY;
        }
        int state = skyState;
        if (state == 0) {
            state = checkSky();
        }
        if (state < 0 || !picker.getClass().getName().startsWith("net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator$$Lambda")) {
            return NO_SKY;
        }
        int water = level(picker.computeFluid(0, 1 << 20, 0));
        int lava = level(picker.computeFluid(0, -(1 << 20), 0));
        if (water == NO_SKY || lava == NO_SKY) {
            return NO_SKY;
        }
        return Math.max(water, lava) + 5;
    }

    /**
     * A status's fluid level read through {@code at} (the field is not public): the lowest height that reads air.
     * NO_SKY when the status is air everywhere (its level then cannot be read but still enters the pressure) or the
     * level is outside +-2^19.
     */
    private static int level(Aquifer.FluidStatus status) {
        int lo = -(1 << 19), hi = 1 << 19;
        if (status.at(lo).isAir() || !status.at(hi).isAir()) {
            return NO_SKY;
        }
        while (hi - lo > 1) { // at(lo) fluid, at(hi) air
            int mid = Math.floorDiv(lo + hi, 2);
            if (status.at(mid).isAir()) {
                hi = mid;
            } else {
                lo = mid;
            }
        }
        return hi;
    }

    /**
     * Highest bound over candidate centre columns: {@code floor}, or the preliminary surface of a column plus 5 when
     * higher. Columns with no surface (Integer.MAX_VALUE) send their centre to the global status and add nothing.
     */
    public static int skyTop(NoiseChunk chunk, int[] cx, int[] cz, int floor) {
        int top = floor;
        Surface direct = surfaceUntouched() && chunk instanceof Surface s ? s : null;
        for (int n = 0; n < cx.length; n++) {
            int p = direct != null ? direct.antimatter$preliminary(cx[n], cz[n]) : chunk.preliminarySurfaceLevel(cx[n], cz[n]);
            if (p != Integer.MAX_VALUE && p + 5 > top) {
                top = p + 5;
            }
        }
        return top;
    }

    private static volatile int surfaceState; // 0 unchecked, 1 vanilla's method untouched, -1 another mod changes it
    /** Sky tops computed and sky tops answered from the cell memo (batched like the block counters). */
    public static final LongAdder TOPS = new LongAdder();
    public static final LongAdder TOP_HITS = new LongAdder();

    private static boolean surfaceUntouched() {
        int st = surfaceState;
        if (st == 0) {
            synchronized (AquiferFast.class) {
                if (surfaceState == 0) {
                    int v = 1;
                    try {
                        if (ForeignMixins.touching("net.minecraft.world.level.levelgen.NoiseChunk",
                                Set.of("preliminarySurfaceLevel", "computePreliminarySurfaceLevel")) != null) {
                            v = -1;
                        }
                    } catch (Throwable t) {
                        v = -1;
                    }
                    surfaceState = v;
                }
                st = surfaceState;
            }
        }
        return st > 0;
    }

    private static synchronized int checkSky() {
        if (skyState != 0) {
            return skyState;
        }
        int state = 1;
        try {
            String other = ForeignMixins.touching("net.minecraft.world.level.levelgen.Aquifer$NoiseBasedAquifer",
                    Set.of("computeSurfaceLevel", "computeRandomizedFluidSurfaceLevel", "computeFluidType", "computeFluid",
                            "getAquiferStatus", "calculatePressure"));
            if (other == null) {
                other = ForeignMixins.touching("net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator",
                        Set.of("createFluidPicker", "lambda$createFluidPicker$4"));
            }
            if (other == null) {
                other = ForeignMixins.touching("net.minecraft.world.level.levelgen.Aquifer$FluidStatus", Set.of("at"));
            }
            if (other != null) {
                state = -1;
                ee.vance.antimatter.core.Log.info("worldgen.aquifer: sky bound stepped aside (" + other + ")");
            }
        } catch (Throwable t) {
            state = -1;
        }
        skyState = state;
        return state;
    }

    private AquiferFast() {
    }

    public static boolean active() {
        if (!Feature.WORLDGEN_AQUIFER.on()) {
            return false;
        }
        if (!checked) {
            check();
        }
        return Feature.WORLDGEN_AQUIFER.on();
    }

    private static synchronized void check() {
        if (checked) {
            return;
        }
        try {
            String other = ForeignMixins.touching("net.minecraft.world.level.levelgen.Aquifer$NoiseBasedAquifer",
                    Set.of("computeSubstance", "getAquiferStatus", "calculatePressure", "computeFluid"));
            if (other != null) {
                Guard.disable(Feature.WORLDGEN_AQUIFER, "another mod changes the aquifer (" + other + ")");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_AQUIFER, t);
        }
        checked = true;
    }

    public static String line() {
        String state = Feature.WORLDGEN_AQUIFER.on() ? "on" : (Guard.blocked(Feature.WORLDGEN_AQUIFER) ? "stepped aside" : "off");
        return "aquifer fast path: " + state + ", " + CALLS.sum() + " blocks, " + SKY.sum() + " in the sky bound, sky tops "
                + TOPS.sum() + " computed and " + TOP_HITS.sum() + " remembered (" + "memo on" + ")";
    }
}
