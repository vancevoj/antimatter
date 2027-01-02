package rip.antimatter.worldgen;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.sim.ForeignMixins;
import net.minecraft.SharedConstants;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

/**
 * Switch and entry points of the fast aquifer (mixins wgaquifer).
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

    }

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
                other = ForeignMixins.touching("net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator", Set.of("doFill"));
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
}
