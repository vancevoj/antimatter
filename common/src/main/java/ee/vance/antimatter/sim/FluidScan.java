package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

import java.util.Set;
import java.util.function.Predicate;

/**
 * Entity fluid scan skip (feature sim.entityFluid, T0).
 *
 * <p>Every entity, every tick, reads the fluid state of every block its box touches to find water and lava (Forge's
 * {@code updateFluidHeightAndDoFluidPushing}). Almost always there is none. A chunk section's block palette lists
 * every state that may be in it; when no state in the palettes of the sections the box covers has a fluid, the scan
 * cannot find any, so it is skipped: vanilla would have found nothing and changed nothing.
 */
public final class FluidScan {
    private static final Predicate<BlockState> HAS_FLUID = s -> s.getFluidState().getType() != Fluids.EMPTY;
    private static volatile int state;
    public static long skipped, scanned;

    private FluidScan() {
    }

    /** Called after the normal unloaded-chunk check. A custom entity may do work
     * in isPushedByFluid even in an empty section. */
    public static boolean dry(Entity entity) {
        if (!ready() || !entity.getClass().getName().startsWith("net.minecraft.")) return false;
        Level level = entity.level();
        if (level.isClientSide && level.getClass() != ClientLevel.class) return false;
        return noFluidIn(level, entity.getBoundingBox());
    }

    public static boolean ready() {
        int s = state;
        if (s == 0) {
            s = check();
        }
        return s > 0 && Feature.SIM_ENTITY_FLUID.on();
    }

    private static synchronized int check() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        try {
            String who = ForeignMixins.touching("net.minecraft.world.entity.Entity",
                    Set.of("updateFluidHeightAndDoFluidPushing", "touchingUnloadedChunk", "isPushedByFluid"));
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.Level", Set.of("getFluidState", "getChunkAt"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.client.multiplayer.ClientLevel",
                        Set.of("getFluidState", "getChunk", "getChunkAt"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.client.multiplayer.ClientChunkCache", Set.of("getChunk"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.server.level.ServerLevel", Set.of("getFluidState", "getChunkAt"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.chunk.LevelChunk", Set.of("getFluidState"));
            }
            if (who == null) {
                who = ForeignMixins.touching("net.minecraft.world.level.chunk.LevelChunkSection", Set.of("getFluidState"));
            }
            if (who != null) {
                Guard.disable(Feature.SIM_ENTITY_FLUID, "another mod owns fluid reads (" + who + ")");
                s = -1;
            } else {
                Log.info("sim.entityFluid: fluid scans skip sections whose palettes hold no fluid");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_ENTITY_FLUID, t);
            s = -1;
        }
        state = s;
        return s;
    }

    /**
     * True when no block the scan would read can hold a fluid: every section covering the scan's block range has a
     * palette without fluid states (or lies outside the build height, where reads return no fluid).
     */
    public static boolean noFluidIn(Level level, AABB box) {
        // Match AABB.deflate, including its reordering of very thin boxes.
        double x0 = box.minX + .001, x1 = box.maxX - .001;
        double y0 = box.minY + .001, y1 = box.maxY - .001;
        double z0 = box.minZ + .001, z1 = box.maxZ - .001;
        int i = Mth.floor(Math.min(x0, x1)), j = Mth.ceil(Math.max(x0, x1));
        int k = Mth.floor(Math.min(y0, y1)), l = Mth.ceil(Math.max(y0, y1));
        int i1 = Mth.floor(Math.min(z0, z1)), j1 = Mth.ceil(Math.max(z0, z1));
        if (i >= j || k >= l || i1 >= j1) {
            skipped++;
            return true;
        }
        int minSec = level.getMinSection(), maxSec = level.getMaxSection();
        for (int sx = i >> 4; sx <= (j - 1) >> 4; sx++) {
            for (int sz = i1 >> 4; sz <= (j1 - 1) >> 4; sz++) {
                LevelChunk chunk = level.getChunk(sx, sz);
                for (int sy = k >> 4; sy <= (l - 1) >> 4; sy++) {
                    if (sy < minSec || sy >= maxSec) {
                        continue;
                    }
                    if (chunk.getSection(sy - minSec).getStates().maybeHas(HAS_FLUID)) {
                        scanned++;
                        return false;
                    }
                }
            }
        }
        skipped++;
        return true;
    }
}
