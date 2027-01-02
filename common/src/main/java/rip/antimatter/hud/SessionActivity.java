package rip.antimatter.hud;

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
    static final class Busy {
        private final long id;
        private final double fraction;

        public Busy(long id, double fraction) {
            this.id = id;
            this.fraction = fraction;
        }

        public long id() { return id; }
        public double fraction() { return fraction; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Busy)) return false;
            Busy that = (Busy) value;
            return this.id == that.id
                    && java.util.Objects.equals(this.fraction, that.fraction);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.id, this.fraction);
        }
    }
    static final class Sample {
        private final long time;
        private final long process;
        private final Map<Long, Long> threads;
        private final double cores;
        private final String busiest;
        private final double fraction;
        private final long used;
        private final long limit;
        private final int low;

        public Sample(long time, long process, Map<Long, Long> threads, double cores, String busiest,
                  double fraction, long used, long limit, int low) {
            this.time = time;
            this.process = process;
            this.threads = threads;
            this.cores = cores;
            this.busiest = busiest;
            this.fraction = fraction;
            this.used = used;
            this.limit = limit;
            this.low = low;
        }

        public long time() { return time; }
        public long process() { return process; }
        public Map<Long, Long> threads() { return threads; }
        public double cores() { return cores; }
        public String busiest() { return busiest; }
        public double fraction() { return fraction; }
        public long used() { return used; }
        public long limit() { return limit; }
        public int low() { return low; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Sample)) return false;
            Sample that = (Sample) value;
            return this.time == that.time
                    && this.process == that.process
                    && java.util.Objects.equals(this.threads, that.threads)
                    && java.util.Objects.equals(this.cores, that.cores)
                    && java.util.Objects.equals(this.busiest, that.busiest)
                    && java.util.Objects.equals(this.fraction, that.fraction)
                    && this.used == that.used
                    && this.limit == that.limit
                    && this.low == that.low;
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.time, this.process, this.threads, this.cores, this.busiest, this.fraction, this.used, this.limit, this.low);
        }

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
            if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean) {
                com.sun.management.OperatingSystemMXBean os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
                process = os.getProcessCpuTime();
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Thread clocks may still be available.
        }
        long now = System.nanoTime();
        long elapsed = previous == null ? 0 : now - previous.time;
        try {
            java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
            if (bean instanceof com.sun.management.ThreadMXBean && bean.isThreadCpuTimeSupported() && bean.isThreadCpuTimeEnabled()) {
                com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) bean;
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
        for (Map.Entry<Long, Long> entry : current.entrySet()) {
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
