package ee.vance.antimatter.core;

import java.util.EnumSet;
import java.util.Set;

/**
 * Crash attribution. Any throwable inside an Antimatter hook switches that feature off for the session,
 * logs one line with the cause, and the game keeps running on the vanilla path.
 */
public final class Guard {
    private static final Set<Feature> FAILED = EnumSet.noneOf(Feature.class);
    /** Off for the session by a failure or a runtime rule (compat, self-test); a menu switch cannot undo it. */
    private static final Set<Feature> BLOCKED = ee.vance.antimatter.plain.LeftOut.blocked();

    private Guard() {
    }

    public static synchronized void fail(Feature f, Throwable t) {
        f.on = false;
        BLOCKED.add(f);
        if (FAILED.add(f)) {
            Log.error("Feature " + f.id + " failed and is off for this session. The game continues on the vanilla path.", t);
        }
    }

    public static synchronized boolean failed(Feature f) {
        return FAILED.contains(f);
    }

    /** Off for the session by a failure or a runtime rule. */
    public static synchronized boolean blocked(Feature f) {
        return BLOCKED.contains(f);
    }

    /** Runtime off switch (for example a compat check that only becomes possible after load). */
    public static synchronized void disable(Feature f, String why) {
        BLOCKED.add(f);
        if (f.on) {
            f.on = false;
            Log.info("Feature " + f.id + " is off: " + why);
        }
    }
}
