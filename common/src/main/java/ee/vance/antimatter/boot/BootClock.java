package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wall clock for startup and world loading. Times are seconds since JVM start, so they line up with
 * launcher timestamps and with ModernFix's "Game took" line.
 *
 * <p>Two timelines: the boot timeline (launch to fully loaded) and the current world timeline
 * (click to playable), which restarts at every world open.
 */
public final class BootClock {
    private static final long JVM_START_MS = jvmStart();
    private static final long NANO0 = System.nanoTime();
    private static final long MS0 = System.currentTimeMillis();

    private static final Map<String, Double> BOOT = new LinkedHashMap<>();
    private static final Map<String, Double> WORLD = new LinkedHashMap<>();
    private static final List<Map<String, Double>> WORLD_HISTORY = new ArrayList<>();
    private static final List<String> WORLD_HISTORY_KIND = new ArrayList<>();
    private static final List<Double> WORLD_HISTORY_T0 = new ArrayList<>();
    private static String worldKind = "";
    private static double worldT0 = -1;

    private BootClock() {
    }

    private static long jvmStart() {
        try {
            // A launch that relaunched itself with JVM flags (JvmBoost) counts from the first process's start.
            String t0 = System.getProperty("antimatter.jvm.t0");
            if (t0 != null) {
                return Long.parseLong(t0);
            }
            return ManagementFactory.getRuntimeMXBean().getStartTime();
        } catch (Throwable t) {
            return System.currentTimeMillis();
        }
    }

    /** Seconds since JVM start. */
    public static double now() {
        return (MS0 - JVM_START_MS) / 1000.0 + (System.nanoTime() - NANO0) / 1e9;
    }

    /** Boot timeline mark. The first mark of a name wins. */
    public static void mark(String name) {
        double t = now();
        MenuFrames.mark(name);
        if (name.equals("loaded.full")) {
            ee.vance.antimatter.boot.cache.Prefetch.loadedAll();
            ShapeMemo.clear();
        }
        InstantHome.mark(name, t);
        if (name.equals("mods.network_registry_lock.end")) {
            SetupLock.loadingDone(); // NeoForge's last loading step: no parallel step follows
        }
        if (!Feature.BOOT_PROBE.on()) {
            return;
        }
        synchronized (BOOT) {
            if (BOOT.putIfAbsent(name, t) != null) {
                return;
            }
        }
        Log.info(String.format("boot %-28s %8.3f s", name, t));
        SetupInventory.mark(name);
        if (name.equals("loaded.full")) {
            SetupInventory.loaded();
        }
    }

    public static double boot(String name) {
        synchronized (BOOT) {
            Double d = BOOT.get(name);
            return d == null ? -1 : d;
        }
    }

    /** Starts a new world timeline (opening, creating or joining a world). */
    public static void worldBegin(String kind) {
        if (!Feature.BOOT_PROBE.on()) {
            return;
        }
        synchronized (WORLD) {
            if (!WORLD.isEmpty()) {
                WORLD_HISTORY.add(new LinkedHashMap<>(WORLD));
                WORLD_HISTORY_KIND.add(worldKind);
                WORLD_HISTORY_T0.add(worldT0);
                if (WORLD_HISTORY.size() > 8) {
                    WORLD_HISTORY.remove(0);
                    WORLD_HISTORY_KIND.remove(0);
                    WORLD_HISTORY_T0.remove(0);
                }
            }
            WORLD.clear();
            worldKind = kind;
            worldT0 = now();
            WORLD.put("open", worldT0);
        }
        Log.info(String.format("world timeline: %s (at %.3f s)", kind, worldT0));
    }

    /** World timeline mark, relative to the last {@link #worldBegin}. First mark of a name wins. */
    public static void world(String name) {
        if (!Feature.BOOT_PROBE.on()) {
            return;
        }
        double t = now();
        synchronized (WORLD) {
            if (worldT0 < 0) {
                worldT0 = t;
                worldKind = "unknown";
                WORLD.put("open", t);
            }
            if (WORLD.putIfAbsent(name, t) != null) {
                return;
            }
        }
        Log.info(String.format("world %-27s %8.3f s (+%.3f)", name, t, t - worldT0));
    }

    /** World timeline mark at an earlier moment {@code t} (seconds since JVM start), for conditions known only later. */
    public static void worldAt(String name, double t) {
        if (!Feature.BOOT_PROBE.on()) {
            return;
        }
        synchronized (WORLD) {
            if (worldT0 < 0 || WORLD.putIfAbsent(name, t) != null) {
                return;
            }
        }
        Log.info(String.format("world %-27s %8.3f s (+%.3f)", name, t, t - worldT0));
    }

    /** Start of the current world timeline (seconds since JVM start), -1 when none. */
    public static double worldStart() {
        synchronized (WORLD) {
            return worldT0;
        }
    }

    public static String worldKind() {
        synchronized (WORLD) {
            return worldKind;
        }
    }

    public static boolean worldHas(String name) {
        synchronized (WORLD) {
            return WORLD.containsKey(name);
        }
    }

    public static double worldElapsed() {
        return worldT0 < 0 ? -1 : now() - worldT0;
    }

    private static void worldTable(List<String> out, String kind, Map<String, Double> marks, double t0) {
        out.add("World timeline (" + kind + ", seconds from start):");
        double prev = t0;
        List<Map.Entry<String, Double>> sorted = new ArrayList<>(marks.entrySet());
        sorted.sort(Map.Entry.comparingByValue());
        for (Map.Entry<String, Double> e : sorted) {
            out.add(String.format("  %-28s %7.2f  (+%.2f)", e.getKey(), e.getValue() - t0, e.getValue() - prev));
            prev = Math.max(prev, e.getValue());
        }
    }

    public static List<String> report() {
        List<String> out = new ArrayList<>();
        synchronized (BOOT) {
            out.add("Boot timeline (seconds since JVM start):");
            double prev = 0;
            for (Map.Entry<String, Double> e : BOOT.entrySet()) {
                out.add(String.format("  %-28s %7.2f  (+%.2f)", e.getKey(), e.getValue(), e.getValue() - prev));
                prev = e.getValue();
            }
        }
        synchronized (WORLD) {
            int from = Math.max(0, WORLD_HISTORY.size() - 3);
            for (int i = from; i < WORLD_HISTORY.size(); i++) {
                worldTable(out, WORLD_HISTORY_KIND.get(i), WORLD_HISTORY.get(i), WORLD_HISTORY_T0.get(i));
            }
            if (!WORLD.isEmpty()) {
                worldTable(out, worldKind, WORLD, worldT0);
            }
        }
        return out;
    }
}
