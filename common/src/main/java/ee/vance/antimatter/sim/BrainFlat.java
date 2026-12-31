package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import java.util.Set;

/**
 * Brain behaviour lists without map iteration (feature sim.brain, T0).
 *
 * <p>Every brain tick, vanilla walks a TreeMap of priorities, a HashMap of activities per priority and a set of
 * behaviours per activity twice (to start stopped behaviours of active activities, and to collect running ones).
 * Those maps only change through {@code addActivityAndRemoveMemoriesWhenStopped} and {@code removeAllBehaviors};
 * here the same walk is kept as flat arrays in exactly that iteration order and rebuilt after either call. The
 * per-activity "is it active" test still runs live, per group, as vanilla does.
 */
public final class BrainFlat {
    private static int state;
    public static long builds;

    private BrainFlat() {
    }

    public static boolean ready() {
        int s = state;
        if (s == 0) {
            s = check();
        }
        return s > 0 && Feature.SIM_BRAIN.on();
    }

    private static synchronized int check() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        try {
            String who = ForeignMixins.touching("net.minecraft.world.entity.ai.Brain", Set.of("startEachNonRunningBehavior",
                    "getRunningBehaviors", "addActivityAndRemoveMemoriesWhenStopped", "removeAllBehaviors", "tickEachRunningBehavior"));
            if (who == null) {
                // The flat arrays mirror these maps; an accessor to them lets code write them outside the two hooks.
                who = ForeignMixins.exposing("net.minecraft.world.entity.ai.Brain", Set.of("availableBehaviorsByPriority"));
            }
            if (who != null) {
                Guard.disable(Feature.SIM_BRAIN, "another mod owns brain behaviour lists (" + who + ")");
                s = -1;
            } else {
                Log.info("sim.brain: brain behaviour walks use flat arrays");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_BRAIN, t);
            s = -1;
        }
        state = s;
        return s;
    }
}
