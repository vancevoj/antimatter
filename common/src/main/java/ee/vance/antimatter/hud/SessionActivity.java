package ee.vance.antimatter.hud;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * The current JVM only. Snapshot counters on an existing background worker, never from the render loop.
 * The process clock includes native and GC work. A named Java thread is useful context, not attribution to a mod.
 */
final class SessionActivity {
    record Busy(long id, double fraction) {}
    record Sample(long time, long process, Map<Long, Long> threads, double cores, String busiest,
                  double fraction, long used, long limit, int low) {
        boolean due(long now) {
            // The worker may have waited in a queue. Space actual counter reads, not job submissions.
            return now - time >= 1_000_000_000L;
        }
    }

    private SessionActivity() {}

    static Sample read(Sample previous, long[] intervals) {
        long process = -1;
        Map<Long, Long> times = new HashMap<>();
        String thread = "";
        double fraction = 0;
        try {
            if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
                process = os.getProcessCpuTime();
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Thread clocks may still be available.
        }
        long now = System.nanoTime();
        long elapsed = previous == null ? 0 : now - previous.time;
        try {
            var bean = ManagementFactory.getThreadMXBean();
            if (bean instanceof com.sun.management.ThreadMXBean mx && mx.isThreadCpuTimeSupported() && mx.isThreadCpuTimeEnabled()) {
                long[] ids = mx.getAllThreadIds();
                long[] ns = mx.getThreadCpuTime(ids);
                for (int i = 0; i < ids.length; i++) {
                    if (ns[i] >= 0) {
                        times.put(ids[i], ns[i]);
                    }
                }
                if (previous != null) {
                    Busy best = busiest(previous.threads, times, elapsed);
                    ThreadInfo info = best.id > 0 ? mx.getThreadInfo(best.id, 0) : null;
                    if (info != null) {
                        thread = info.getThreadName();
                        fraction = best.fraction;
                    }
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Some runtimes do not supply the optional process or thread clocks. Keep the other rows.
        }
        Runtime rt = Runtime.getRuntime();
        double cores = previous == null ? -1 : cores(previous.process, process, elapsed);
        return new Sample(now, process, times, cores, thread, fraction, rt.totalMemory() - rt.freeMemory(),
                rt.maxMemory(), low(intervals));
    }

    static double cores(long previous, long current, long elapsed) {
        return elapsed <= 0 || previous < 0 || current < previous ? -1 : (double) (current - previous) / elapsed;
    }

    static Busy busiest(Map<Long, Long> previous, Map<Long, Long> current, long elapsed) {
        long id = -1;
        double largest = 0;
        for (var entry : current.entrySet()) {
            double fraction = cores(previous.getOrDefault(entry.getKey(), -1L), entry.getValue(), elapsed);
            if (fraction > largest) {
                id = entry.getKey();
                largest = fraction;
            }
        }
        return new Busy(id, Math.min(1, largest));
    }

    /** FPS over the slowest 1% of real frame intervals. The caller owns a private copy. */
    static int low(long[] intervals) {
        if (intervals.length < 100) {
            return -1;
        }
        Arrays.sort(intervals);
        int count = (intervals.length + 99) / 100;
        long sum = 0;
        for (int i = intervals.length - count; i < intervals.length; i++) {
            sum += intervals[i];
        }
        return (int) Math.round(count * 1e9 / sum);
    }
}
