package ee.vance.antimatter.sim;

import com.sun.management.GarbageCollectionNotificationInfo;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.probe.Watch;

import javax.management.NotificationEmitter;
import javax.management.openmbean.CompositeData;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Server tick measurements (sim.stats): tick time from the start to the end of each server tick, bytes allocated by
 * the server thread during the tick (the JVM's exact per-thread counter), and GC pauses from the collector's own
 * notifications. Costs two counter reads per tick.
 */
public final class SimStats {
    public static final int RING = 1200;
    private static final long[] tickNs = new long[RING];
    private static final long[] tickBytes = new long[RING];
    private static final long[] tickEnd = new long[RING];
    private static int n;
    private static long t0, b0;
    private static long ticks;
    /** Weak: a thread that has ended still knows its work, and that is the whole server with its worlds. */
    private static java.lang.ref.WeakReference<Thread> serverThread = new java.lang.ref.WeakReference<>(null);
    private static final com.sun.management.ThreadMXBean THREADS = threads();

    /** GC pauses since start: count, sum and max in microseconds, plus the last minute. */
    private static final Object GC_LOCK = new Object();
    private static long gcCount, gcSumUs, gcMaxUs;
    private static final long[] gcWhen = new long[256];
    private static final long[] gcUs = new long[256];
    private static int gcN;
    private static boolean gcHooked;

    private SimStats() {
    }

    private static int session = -1;

    public static void tickStart() {
        if (!Feature.SIM_STATS.on()) {
            return;
        }
        long now = System.nanoTime();
        Watch.tick(now);
        if (!Watch.on()) {
            // Nobody looks: no thread counters, no timers (the GC listener only runs on a collection).
            t0 = 0;
            return;
        }
        if (session != Watch.session()) {
            session = Watch.session();
            n = 0;
        }
        try {
            if (serverThread.get() != Thread.currentThread()) serverThread = new java.lang.ref.WeakReference<>(Thread.currentThread());
            b0 = THREADS != null ? THREADS.getCurrentThreadAllocatedBytes() : 0;
            t0 = System.nanoTime();
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_STATS, t);
        }
    }

    public static void tickEnd() {
        if (!Feature.SIM_STATS.on() || t0 == 0) {
            return;
        }
        try {
            long now = System.nanoTime();
            long b = THREADS != null ? THREADS.getCurrentThreadAllocatedBytes() : 0;
            int i = n++ % RING;
            tickNs[i] = now - t0;
            tickBytes[i] = b - b0;
            tickEnd[i] = now;
            ticks++;
            t0 = 0;
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_STATS, t);
        }
    }

    private static long beStart;
    /** Block entity phase time of server levels, summed since the last read. */
    public static long bePhaseTotalNs;

    public static void bePhaseStart() {
        beStart = Watch.on() ? System.nanoTime() : 0;
    }

    public static void bePhaseEnd() {
        if (beStart != 0) {
            long d = System.nanoTime() - beStart;
            bePhaseTotalNs += d;
            beStart = 0;
        }
    }

    public static void reset() {
        n = 0;
        ticks = 0;
        t0 = 0;
        bePhaseTotalNs = 0;
        synchronized (GC_LOCK) {
            gcCount = gcSumUs = gcMaxUs = 0;
            gcN = 0;
        }
    }

    /** Hooks GC pause notifications once (pauses only; concurrent cycles are not pauses). */
    public static synchronized void hookGc() {
        if (gcHooked) {
            return;
        }
        gcHooked = true;
        try {
            for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                if (!(gc instanceof NotificationEmitter em)) {
                    continue;
                }
                em.addNotificationListener((note, hb) -> {
                    if (!GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(note.getType())) {
                        return;
                    }
                    GarbageCollectionNotificationInfo info = GarbageCollectionNotificationInfo.from((CompositeData) note.getUserData());
                    String name = info.getGcName();
                    // G1 and ZGC report concurrent work as its own collector: not a pause.
                    if (name.contains("Concurrent") || name.contains("Cycles")) {
                        return;
                    }
                    long us = info.getGcInfo().getDuration() * 1000L;
                    synchronized (GC_LOCK) {
                        gcCount++;
                        gcSumUs += us;
                        gcMaxUs = Math.max(gcMaxUs, us);
                        int k = gcN++ % gcWhen.length;
                        gcWhen[k] = System.nanoTime();
                        gcUs[k] = us;
                    }
                }, null, null);
            }
        } catch (Throwable t) {
            // Stats only.
        }
    }

    /** Snapshot over the last {@code window} ticks: mean, p50, p99, max ms; KB per tick; MB/s of wall time. */
    public static double[] window(int window) {
        int have = Math.min(n, RING);
        int w = Math.min(window, have);
        if (w == 0) {
            return new double[7];
        }
        long[] t = new long[w];
        long bytes = 0;
        double sum = 0;
        for (int k = 0; k < w; k++) {
            int i = Math.floorMod(n - 1 - k, RING);
            t[k] = tickNs[i];
            sum += tickNs[i];
            bytes += tickBytes[i];
        }
        Arrays.sort(t);
        long first = tickEnd[Math.floorMod(n - w, RING)];
        long last = tickEnd[Math.floorMod(n - 1, RING)];
        double wallS = w > 1 ? (last - first) / 1e9 * w / (w - 1) : 0.05;
        return new double[]{
                sum / w / 1e6,
                t[w / 2] / 1e6,
                t[Math.min(w - 1, (int) Math.ceil(w * 0.99) - 1)] / 1e6,
                t[w - 1] / 1e6,
                bytes / 1024.0 / w,
                wallS > 0 ? bytes / 1e6 / wallS : 0,
                w};
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        if (!Feature.SIM_STATS.on()) {
            out.add("sim.stats is off");
            return out;
        }
        boolean fresh = !Watch.on();
        Watch.look();
        if (fresh) {
            out.add("Antimatter measures only while you look: collecting server ticks now, ask again in a minute.");
        }
        double[] a = window(100);
        double[] b = window(RING);
        out.add(String.format(Locale.ROOT, "Server tick, last %d: mean %.2f ms, p50 %.2f, p99 %.2f, max %.2f", (int) a[6], a[0], a[1], a[2], a[3]));
        out.add(String.format(Locale.ROOT, "Server tick, last %d: mean %.2f ms, p50 %.2f, p99 %.2f, max %.2f", (int) b[6], b[0], b[1], b[2], b[3]));
        out.add(String.format(Locale.ROOT, "Server thread allocation: %.0f KB per tick, %.1f MB/s", b[4], b[5]));
        out.add(String.format(Locale.ROOT, "Block entity phase: %.2f ms per tick on average since start", ticks == 0 ? 0 : bePhaseTotalNs / 1e6 / ticks));
        long now = System.nanoTime();
        long lastMinCount = 0, lastMinMax = 0, lastMinSum = 0;
        synchronized (GC_LOCK) {
            for (int k = 0; k < Math.min(gcN, gcWhen.length); k++) {
                if (now - gcWhen[k] < 60_000_000_000L) {
                    lastMinCount++;
                    lastMinSum += gcUs[k];
                    lastMinMax = Math.max(lastMinMax, gcUs[k]);
                }
            }
            out.add(String.format(Locale.ROOT, "GC pauses: last minute %d (sum %.0f ms, max %.0f ms); since start %d (max %.0f ms)",
                    lastMinCount, lastMinSum / 1000.0, lastMinMax / 1000.0, gcCount, gcMaxUs / 1000.0));
        }
        out.add(String.format(Locale.ROOT, "Entity queries (sim.entityQuery %s): %d queries, %d section walks, %d vanilla fallbacks",
                Feature.SIM_ENTITY_QUERY.on() ? "on" : "off", EntityQuery.queries, EntityQuery.sections, EntityQuery.fallbacks));
        if (Feature.SIM_SECTION_INDEX.onAtStart()) {
            out.add(SectionIndex.stats());
            out.add("Entity searches skipped for absent classes (client and server) " + EntityPresence.skipped);
        }
        out.add(String.format(Locale.ROOT, "Collisions (sim.collide %s): %d moves, %d full blocks without shapes, %d other shapes",
                Feature.SIM_COLLIDE.on() ? "on" : "off", Collide.calls, Collide.fullHits, Collide.shapeHits));
        out.add(String.format(Locale.ROOT, "Entity collisions: %d queries, %d via collidable lists, %d candidates skipped by class",
                Collide.entityCollisionQueries, Collide.collidableWalks, Collide.entityCollisionSkips));
        out.add(String.format(Locale.ROOT, "Entity fluid scans (sim.entityFluid %s): %d skipped, %d scanned",
                Feature.SIM_ENTITY_FLUID.on() ? "on" : "off", FluidScan.skipped, FluidScan.scanned));
        out.add(String.format(Locale.ROOT, "Brain arrays (sim.brain %s): %d built",
                Feature.SIM_BRAIN.on() ? "on" : "off", BrainFlat.builds));
        out.add(String.format(Locale.ROOT, "Hopper container queries (sim.hopper %s): %d answered from the item handler lookup",
                Feature.SIM_HOPPER.on() ? "on" : "off", HopperQuery.saved));
        out.add(String.format(Locale.ROOT, "Chunk lookups (sim.chunkAccess %s): %d reused, %d through the chunk cache",
                Feature.SIM_CHUNK_ACCESS.on() ? "on" : "off", ChunkAccess.hits, ChunkAccess.misses));
        out.add(String.format(Locale.ROOT, "Chunk ticking (sim.chunkTick %s): %s; chunk loop %.3f ms, scheduled ticks %.3f ms per tick since start",
                Feature.SIM_CHUNK_TICK.on() ? "on" : "off", ChunkTick.stats(), ticks == 0 ? 0 : ChunkTick.chunkPhaseTotalNs / 1e6 / ticks,
                ticks == 0 ? 0 : ChunkTick.ticksPhaseTotalNs / 1e6 / ticks));
        out.addAll(SimSetup.extraLines());
        return out;
    }

    private static com.sun.management.ThreadMXBean threads() {
        try {
            if (ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean t && t.isThreadAllocatedMemorySupported()) {
                if (!t.isThreadAllocatedMemoryEnabled()) {
                    t.setThreadAllocatedMemoryEnabled(true);
                }
                return t;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Copies of the raw ring (oldest first): tick ns and bytes. */
    public static long[][] raw(int window) {
        int have = Math.min(n, RING);
        int w = Math.min(window, have);
        long[] t = new long[w], by = new long[w];
        for (int k = 0; k < w; k++) {
            int i = Math.floorMod(n - w + k, RING);
            t[k] = tickNs[i];
            by[k] = tickBytes[i];
        }
        return new long[][]{t, by};
    }
}
