package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.Set;

/** A repeated hopper lookup in the local world can reuse a recent empty box until an entity changes. */
public final class HopperQuery {
    private static int state;
    /** Moves on every entity add, move or remove on a server level. */
    public static long entityEpoch;
    private static java.lang.ref.WeakReference<Level> memoLevel = new java.lang.ref.WeakReference<>(null);
    private static final int MASK = 255;
    private static final AABB[] BOX = new AABB[MASK + 1];
    private static final long[] EPOCH = new long[MASK + 1];
    private static final long[] TICK = new long[MASK + 1];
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

    public static void empty(Level level, AABB box) {
        if (level != memoLevel.get()) {
            java.util.Arrays.fill(BOX, null);
            memoLevel = new java.lang.ref.WeakReference<>(level);
        }
        int i = box.hashCode() & MASK;
        BOX[i] = box;
        EPOCH[i] = entityEpoch;
        TICK[i] = level.getGameTime();
    }

    public static boolean knownEmpty(Level level, AABB box) {
        int i = box.hashCode() & MASK;
        if (level == memoLevel.get() && EPOCH[i] == entityEpoch && TICK[i] == level.getGameTime() && box.equals(BOX[i])) {
            saved++;
            return true;
        }
        return false;
    }

    public static void clear() {
        memoLevel.clear();
    }
}
