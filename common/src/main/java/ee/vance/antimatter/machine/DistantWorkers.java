package ee.vance.antimatter.machine;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.neoforged.fml.ModList;

/** Opt-in launch setting. Only the public DH config interfaces are resolved and only at load completion. */
public final class DistantWorkers {
    private static final int CAP = 2;

    private DistantWorkers() {}

    public static void apply() {
        try {
            if (!Feature.DISTANT_WORKERS.on() || !ModList.get().isLoaded("distanthorizons")) return;
            // No dependency on DH at compile time, and no link to its implementation classes.
            var field = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed").getField("configs");
            var configs = field.get(null);
            if (configs == null) {
                Guard.disable(Feature.DISTANT_WORKERS, "Distant Horizons config unavailable");
                return;
            }
            int previous = limit(field.getType(), configs);
            if (previous > CAP) {
                Log.info("Distant Horizons worker limit applied for this launch, " + previous + " to " + CAP);
            } else {
                Log.info("Distant Horizons worker limit left unchanged");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.DISTANT_WORKERS, t);
        }
    }

    /** Returns the original count after a successful override. Never change the stored setting or clear another override. */
    static int limit(Class<?> api, Object configs) throws ReflectiveOperationException {
        var multi = api.getMethod("multiThreading");
        var count = multi.getReturnType().getMethod("threadCount");
        var threads = count.invoke(multi.invoke(configs));
        var value = count.getReturnType();
        if (!Boolean.TRUE.equals(value.getMethod("getCanBeOverrodeByApi").invoke(threads))) return 0;
        if (value.getMethod("getApiValue").invoke(threads) != null) return 0;
        if (!(value.getMethod("getValue").invoke(threads) instanceof Integer current) || current <= CAP) return 0;
        var min = value.getMethod("getMinValue").invoke(threads);
        var max = value.getMethod("getMaxValue").invoke(threads);
        if ((min != null && (!(min instanceof Integer floor) || floor > CAP))
                || (max != null && (!(max instanceof Integer ceiling) || ceiling < CAP))) return 0;
        var set = value.getMethod("setValue", Object.class, String.class);
        if (!Boolean.TRUE.equals(set.invoke(threads, CAP, "Antimatter"))) return 0;
        return Integer.valueOf(CAP).equals(value.getMethod("getValue").invoke(threads)) ? current : 0;
    }
}
