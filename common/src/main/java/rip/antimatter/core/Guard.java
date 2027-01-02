package rip.antimatter.core;

import java.util.EnumMap;
import java.util.Map;

/** A feature that fails is switched off for this session and the game goes on without it. */
public final class Guard {
    private static final Map<Feature, String> OFF = new EnumMap<Feature, String>(Feature.class);

    private static final java.util.Set<Feature> faults = java.util.EnumSet.noneOf(Feature.class);
    public static synchronized boolean blocked(Feature f) { return OFF.containsKey(f) && !faults.contains(f); }
    public static synchronized boolean failed(Feature f) { return faults.contains(f); }

    private Guard() {
    }

    public static synchronized void fail(Feature f, String where, Throwable t) {
        if (OFF.containsKey(f)) return;
        faults.add(f);
        OFF.put(f, where);
        f.on = false;
        Log.error(f.id + " failed (" + where + ") and is off until the next start", t);
    }

    /** Off because something here does not fit it (a graphics driver, another mod), not because it failed. */
    public static synchronized void off(Feature f, String why) {
        if (OFF.containsKey(f)) return;
        OFF.put(f, why);
        f.on = false;
        Log.info(f.id + " is off: " + why);
    }

    public static synchronized String reason(Feature f) { return OFF.get(f); }

    public static synchronized String stats() { return OFF.toString(); }
}
