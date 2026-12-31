package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.Set;

/**
 * Hopper container lookups without the duplicate entity query (feature sim.hopper, T0).
 *
 * <p>For every hopper that pulls or pushes, NeoForge's item handler hook first queries all living entities in the
 * one-block box in front of it ({@code VanillaInventoryCodeHooks.getItemHandlerAt}); when it finds no handler,
 * vanilla's own {@code getContainerAt} queries the very same box again for living container entities. An idle hopper
 * under air does both every tick. When the first query found no living entity at all and no entity has been added,
 * moved or removed since (an epoch moved by the entity manager's callbacks), the second query cannot find one either,
 * so its empty answer is given without walking the sections.
 */
public final class HopperQuery {
    private static int state;
    /** Moves on every entity add, move or remove on a server level. */
    public static long entityEpoch;
    private static Level memoLevel;
    private static double m0, m1, m2, m3, m4, m5;
    private static long memoEpoch = -1;
    public static long saved;

    private HopperQuery() {
    }

    public static boolean ready() {
        int s = state;
        if (s == 0) {
            s = check();
        }
        return s > 0 && Feature.SIM_HOPPER.on();
    }

    private static synchronized int check() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        try {
            String who = ForeignMixins.touching("net.minecraft.world.level.block.entity.HopperBlockEntity",
                    Set.of("getEntityContainer", "getContainerAt", "getSourceContainer", "getAttachedContainer"));
            if (who == null) {
                who = ForeignMixins.touching("net.neoforged.neoforge.items.VanillaInventoryCodeHooks", Set.of("getItemHandlerAt"));
            }
            if (who != null) {
                Guard.disable(Feature.SIM_HOPPER, "another mod owns hopper container lookups (" + who + ")");
                s = -1;
            } else {
                Log.info("sim.hopper: a hopper's second entity query reuses the first one's empty answer");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_HOPPER, t);
            s = -1;
        }
        state = s;
        return s;
    }

    /** The item handler hook's query over all living entities in this box came back empty. */
    public static void noLivingEntities(Level level, AABB box) {
        memoLevel = level;
        m0 = box.minX;
        m1 = box.minY;
        m2 = box.minZ;
        m3 = box.maxX;
        m4 = box.maxY;
        m5 = box.maxZ;
        memoEpoch = entityEpoch;
    }

    /** True when the same box was just found free of living entities and nothing moved since. */
    public static boolean knownEmpty(Level level, AABB box) {
        if (level == memoLevel && memoEpoch == entityEpoch && box.minX == m0 && box.minY == m1 && box.minZ == m2
                && box.maxX == m3 && box.maxY == m4 && box.maxZ == m5) {
            saved++;
            return true;
        }
        return false;
    }

    public static void clear() {
        memoLevel = null;
        memoEpoch = -1;
    }
}
