package ee.vance.antimatter.memory;

import com.sun.management.GarbageCollectionNotificationInfo;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;

import javax.management.NotificationEmitter;
import javax.management.openmbean.CompositeData;
import java.lang.management.BufferPoolMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryUsage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Memory facts from the JVM's own counters: heap after each GC, every GC pause, metaspace, direct buffers, RSS,
 * and exact bytes allocated by the render and server threads (TLAB accounting, not sampling).
 *
 * <p>Read by {@code /antimatter memory}.
 */
public final class MemStats {
    private static final int WINDOW = 64;
    /** Pause end times (ms since JVM start) and durations (ms) of the last pauses, ring buffer. */
    private static final long[] PAUSE_END = new long[4096];
    private static final float[] PAUSE_MS = new float[4096];
    private static int pauses;
    private static volatile long heapAfterGc = -1;
    private static volatile long minHeapAfterGc = Long.MAX_VALUE;
    private static volatile Thread serverThread;
    private static volatile Thread renderThread;
    private static long lastServerAlloc = -1, lastServerTicks, lastRenderAlloc = -1, lastLook;
    private static volatile double serverKbPerTick = -1, serverMbPerSec = -1, renderMbPerSec = -1;
    private static volatile long serverTicks;
    private static boolean started;

    private MemStats() {
    }

    public static synchronized void start() {
        if (started || !Feature.MEM_PROBE.on()) {
            return;
        }
        started = true;
        try {
            for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                if (gc instanceof NotificationEmitter em) {
                    em.addNotificationListener((n, h) -> {
                        if (GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(n.getType())) {
                            onGc(GarbageCollectionNotificationInfo.from((CompositeData) n.getUserData()));
                        }
                    }, null, null);
                }
            }
            if (ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean t && t.isThreadAllocatedMemorySupported()) {
                t.setThreadAllocatedMemoryEnabled(true);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_PROBE, t);
        }
    }

    private static void onGc(GarbageCollectionNotificationInfo info) {
        try {
            var gi = info.getGcInfo();
            String name = info.getGcName();
            // G1: "G1 Young Generation" = young and mixed pauses, "G1 Old Generation" = full GC pauses,
            // "G1 Concurrent GC" = remark and cleanup pauses (the concurrent marking itself is not a pause).
            boolean pause = !name.contains("Concurrent") || info.getGcAction().contains("Pause") || gi.getDuration() < 50;
            long used = 0;
            for (Map.Entry<String, MemoryUsage> e : gi.getMemoryUsageAfterGc().entrySet()) {
                if (!e.getKey().contains("Metaspace") && !e.getKey().contains("Class") && !e.getKey().contains("Code")) {
                    used += e.getValue().getUsed();
                }
            }
            synchronized (MemStats.class) {
                if (pause) {
                    int i = pauses++ % PAUSE_END.length;
                    PAUSE_END[i] = gi.getEndTime();
                    PAUSE_MS[i] = gi.getDuration();
                }
                heapAfterGc = used;
                if (!info.getGcCause().contains("Humongous")) {
                    minHeapAfterGc = Math.min(minHeapAfterGc, used);
                }
            }
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_PROBE, t);
        }
    }

    /** Called once per server tick on the server thread. */
    public static void serverTick() {
        serverThread = Thread.currentThread();
        serverTicks++;
    }

    /** The server stopped: its thread would keep the whole server, and with it the world, in memory. */
    static void serverStopped() {
        serverThread = null;
        synchronized (MemStats.class) {
            lastServerAlloc = -1;
        }
    }

    public static void renderThread(Thread t) {
        renderThread = t;
    }

    private static long allocated(Thread t) {
        if (t != null && ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean m) {
            return m.getThreadAllocatedBytes(t.threadId());
        }
        return -1;
    }

    /** Pauses in the last {@code windowMs}: count, total ms, max ms. */
    static synchronized double[] pausesIn(long windowMs) {
        long now = ManagementFactory.getRuntimeMXBean().getUptime();
        int n = 0;
        double tot = 0, max = 0;
        for (int k = 0; k < Math.min(pauses, PAUSE_END.length); k++) {
            int i = (pauses - 1 - k) % PAUSE_END.length;
            if (now - PAUSE_END[i] > windowMs) {
                break;
            }
            n++;
            tot += PAUSE_MS[i];
            max = Math.max(max, PAUSE_MS[i]);
        }
        return new double[]{n, tot, max};
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        var mem = ManagementFactory.getMemoryMXBean();
        long max = mem.getHeapMemoryUsage().getMax(), committed = mem.getHeapMemoryUsage().getCommitted();
        out.add(String.format(Locale.ROOT, "Heap: %d MB after the last GC (lowest %d MB), %d MB in use now, %d MB committed of %d MB max",
                heapAfterGc >> 20, minHeapAfterGc == Long.MAX_VALUE ? -1 : minHeapAfterGc >> 20,
                mem.getHeapMemoryUsage().getUsed() >> 20, committed >> 20, max >> 20));
        double[] p = pausesIn(60_000);
        out.add(String.format(Locale.ROOT, "GC pauses, last minute: %d, %.0f ms total, longest %.1f ms", (int) p[0], p[1], p[2]));
        long meta = 0, cls = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getName().equals("Metaspace")) {
                meta = pool.getUsage().getUsed();
            } else if (pool.getName().equals("Compressed Class Space")) {
                cls = pool.getUsage().getUsed();
            }
        }
        long direct = 0;
        for (BufferPoolMXBean b : ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class)) {
            direct += b.getMemoryUsed();
        }
        out.add(String.format(Locale.ROOT, "Metaspace %d MB (class space %d MB), %d classes; NIO buffers %d MB; process RSS %s",
                meta >> 20, cls >> 20, ManagementFactory.getClassLoadingMXBean().getLoadedClassCount(), direct >> 20, rss()));
        long now = System.nanoTime();
        long sa = allocated(serverThread), ra = allocated(renderThread);
        long st = serverTicks;
        synchronized (MemStats.class) {
            if (lastLook > 0) {
                double secs = (now - lastLook) / 1e9;
                if (sa >= 0 && lastServerAlloc >= 0) {
                    serverMbPerSec = (sa - lastServerAlloc) / 1e6 / secs;
                    if (st > lastServerTicks) {
                        serverKbPerTick = (sa - lastServerAlloc) / 1024.0 / (st - lastServerTicks);
                    }
                }
                if (ra >= 0 && lastRenderAlloc >= 0) {
                    renderMbPerSec = (ra - lastRenderAlloc) / 1e6 / secs;
                }
            }
            lastLook = now;
            lastServerAlloc = sa;
            lastRenderAlloc = ra;
            lastServerTicks = st;
        }
        out.add(String.format(Locale.ROOT, "Allocation (exact, since the last look): render thread %s MB/s; server thread %s MB/s, %s KB per tick",
                renderMbPerSec < 0 ? "n/a" : String.format(Locale.ROOT, "%.1f", renderMbPerSec),
                serverMbPerSec < 0 ? "n/a" : String.format(Locale.ROOT, "%.1f", serverMbPerSec),
                serverKbPerTick < 0 ? "n/a" : String.format(Locale.ROOT, "%.0f", serverKbPerTick)));
        return out;
    }

    static String rss() {
        try {
            for (String l : Files.readAllLines(Path.of("/proc/self/status"))) {
                if (l.startsWith("VmRSS:")) {
                    return (Long.parseLong(l.replaceAll("[^0-9]", "")) >> 10) + " MB";
                }
            }
        } catch (Throwable ignored) {
        }
        return "n/a";
    }
}
