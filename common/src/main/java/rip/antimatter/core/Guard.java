package rip.antimatter.core;

import java.util.EnumSet;
import java.util.Set;

/**
 * Crash attribution. Any throwable inside an Antimatter hook switches that feature off for the session,
 * logs one line with the cause, and the game keeps running on the vanilla path.
 */
public final class Guard {
    private static final Set<Feature> FAILED = EnumSet.noneOf(Feature.class);
    /** Off for the session by a failure or a runtime rule (compat, self-test); a menu switch cannot undo it. */
    private static final Set<Feature> BLOCKED = rip.antimatter.plain.LeftOut.blocked();

    private static final java.util.Map<Feature, String> WHY = new java.util.EnumMap<>(Feature.class);

    private Guard() {
    }

    public static synchronized void fail(Feature f, Throwable t) {
        f.on = false;
        BLOCKED.add(f);
        if (FAILED.add(f)) {
            WHY.put(f, where(t));
            Log.error("Feature " + f.id + " failed and is off for this session. The game continues on the vanilla path.", t);
        }
    }

    /** The kind of error and the place in Antimatter's own code, such as "NullPointerException Occlusion.draw 120". No text of the error: it could name a file. */
    static String where(Throwable t) {
        Throwable root = t;
        for (int i = 0; i < 8 && root.getCause() != null; i++) root = root.getCause();
        String at = "";
        for (StackTraceElement e : root.getStackTrace()) {
            if (!e.getClassName().startsWith("rip.antimatter.")) continue;
            at = " " + e.getClassName().substring(e.getClassName().lastIndexOf('.') + 1) + "." + e.getMethodName() + " " + e.getLineNumber();
            break;
        }
        String s = (root.getClass().getSimpleName() + at).replaceAll("[^\\w. -]", "");
        return s.length() <= 120 ? s : s.substring(0, 120);
    }

    public static synchronized String why(Feature f) {
        return WHY.getOrDefault(f, "");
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
