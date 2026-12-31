package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.sim.ForeignMixins;
import net.minecraft.SharedConstants;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;

import java.util.Set;
import java.util.concurrent.atomic.LongAdder;

/**
 * Switch, counters and entry points of the fast aquifer (mixins wgaquifer).
 *
 * <p>The game asks for every open block of a new chunk which of the twelve pool centres around it are the four nearest.
 * The twelve only change when the block leaves a 16 by 12 by 16 cell, so their positions and the part of the distance
 * that belongs to the column are kept, the two nearest are searched per block, and the third and fourth only where the
 * two nearest are so close to each other that the game looks at them. Columns are walked in one loop: solid blocks are
 * answered by their density alone.
 */
public final class AquiferFast {
    /** The game's noise aquifer with the fast search (NoiseBasedAquiferMixin). Not for two threads at once, like the game's. */
    public interface Fast {
        /** What {@code computeSubstance} answers and what it leaves in the update flag. */
        BlockState antimatter$compute(int blockX, int blockY, int blockZ, double density);

        /** The highest index of a column that is not air, -1 without one. {@code last} is the density of index {@code size - 1}. */
        int antimatter$top(int blockX, int minBlockY, int blockZ, DensityBuffer density, int last, int size);

        /**
         * From this height up no density of the chunk is above 0 (known when the density is made). Where the game does
         * not search for centres any more and the world's own fluid has ended too, the columns need not be walked.
         */
        void antimatter$airFrom(int blockY);

        /** The blocks of a column up to {@code top} and which of its fluids start flowing. {@code first} is the density of index 0. */
        void antimatter$fill(int blockX, int minBlockY, int blockZ, DensityBuffer density, int first, int top, BlockState[] blocks, java.util.BitSet updates);
    }

    /** Columns walked by the fast loop, and the open blocks in them that needed the search. */
    public static final LongAdder COLUMNS = new LongAdder();
    public static final LongAdder OPEN = new LongAdder();
    private static volatile boolean checked;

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
                    Set.of("computeSubstance", "getAquiferStatus", "calculatePressure", "similarity", "getIndex"));
            if (other == null) {
                other = ForeignMixins.touching("net.minecraft.world.level.levelgen.NoiseChunk", Set.of("findColumnMaxY", "prepareColumn"));
            }
            if (other != null) {
                Guard.disable(Feature.WORLDGEN_AQUIFER, "another mod changes the aquifer (" + other + ")");
            } else if (SharedConstants.DEBUG_DISABLE_FLUID_GENERATION) {
                Guard.disable(Feature.WORLDGEN_AQUIFER, "fluids are switched off for debugging");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_AQUIFER, t);
        }
        checked = true;
    }

    private static volatile int picker;   // 0 not looked at, 1 the game's own, -1 another mod changes how it is made

    /**
     * Whether the world's own fluid is the game's: lava below -54 or the sea level, whichever is lower, and one level of
     * the sea for everything above. Then a block of air at -54 or higher has only air above it.
     */
    public static boolean gameFluid(Aquifer.FluidPicker fluid) {
        if (!fluid.getClass().getName().startsWith("net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator$$Lambda")) {
            return false;
        }
        if (picker == 0) {
            int state = -1;
            try {
                if (ForeignMixins.touching("net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator", Set.of()) == null
                        && ForeignMixins.touching("net.minecraft.world.level.levelgen.Aquifer$FluidStatus", Set.of()) == null) {
                    state = 1;
                }
            } catch (Throwable t) {
                // not known: walk the columns
            }
            picker = state;
        }
        return picker > 0;
    }

    /** One block outside of the column loops (carvers): the fast search where it is there, the game's method otherwise. */
    public static BlockState block(Aquifer aquifer, int blockX, int blockY, int blockZ, double density) {
        return aquifer instanceof Fast f && active() ? f.antimatter$compute(blockX, blockY, blockZ, density) : aquifer.computeSubstance(blockX, blockY, blockZ, density);
    }

    public static String line() {
        String state = Feature.WORLDGEN_AQUIFER.on() ? "on" : (Guard.blocked(Feature.WORLDGEN_AQUIFER) ? "stepped aside" : "off");
        return "aquifer: " + state + ", " + COLUMNS.sum() + " columns, " + OPEN.sum() + " open blocks searched";
    }
}
