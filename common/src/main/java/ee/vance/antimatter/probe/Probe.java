package ee.vance.antimatter.probe;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.frame.FrameTimeline;
import ee.vance.antimatter.frame.GpuTimer;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Per-frame record of the last few thousand frames: present time, the motion instant we used, the instant vanilla
 * would have used (millisecond clock at frame start), CPU and GPU time. Stats compare both motion timelines against
 * the present timeline in the same run, so the gain is visible live, without a second run.
 */
public final class Probe {
    public static final int N = 4096;
    private static final long[] PRESENT = new long[N];
    private static final long[] OURS = new long[N];
    private static final long[] VANILLA = new long[N];
    private static final float[] CPU = new float[N];
    private static final float[] GPU = new float[N];
    private static final float[] YAW = new float[N];
    private static final float[] ALLOC_KB = new float[N];
    private static final long[] BEGIN = new long[N];
    private static final float[] LAT_MS = new float[N];
    private static final com.sun.management.ThreadMXBean THREADS = threads();
    private static long lastAlloc = -1;
    private static final double[] CX = new double[N];
    private static final double[] CY = new double[N];
    private static final double[] CZ = new double[N];
    private static float camYaw;
    private static double camX;
    private static double camY;
    private static double camZ;
    private static long count;

    private static long pendingNow;
    private static long pendingOurs;

    private Probe() {
    }

    private static com.sun.management.ThreadMXBean threads() {
        try {
            var b = java.lang.management.ManagementFactory.getThreadMXBean();
            if (b instanceof com.sun.management.ThreadMXBean t && t.isThreadAllocatedMemorySupported()) {
                t.setThreadAllocatedMemoryEnabled(true);
                return t;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Bytes the render thread allocated during the last frame (exact, from the JVM's TLAB counters). */
    private static float allocKb() {
        if (THREADS == null) {
            return 0;
        }
        long now = THREADS.getCurrentThreadAllocatedBytes();
        float kb = lastAlloc < 0 ? 0 : (now - lastAlloc) / 1024f;
        lastAlloc = now;
        return kb;
    }

    public static void onSample(long now, long ours) {
        pendingNow = now;
        pendingOurs = ours;
    }

    /** Camera as rendered this frame (from the camera angles event), for on-screen judder. */
    public static void onCamera(float yaw, double x, double y, double z) {
        camYaw = yaw;
        camX = x;
        camY = y;
        camZ = z;
    }

    private static int session = -1;

    public static void onPresent(long now) {
        if (!Feature.PROBE.on() || !Watch.on()) {
            pendingNow = 0;
            pendingOurs = 0;
            return;
        }
        if (session != Watch.session()) {
            // Looking again after a quiet time: frames from before it would read as one long frame.
            session = Watch.session();
            count = 0;
            lastAlloc = -1;
        }
        int i = (int) (count % N);
        PRESENT[i] = now;
        OURS[i] = pendingOurs != 0 ? pendingOurs : FrameTimeline.begin();
        long v = pendingNow != 0 ? pendingNow : FrameTimeline.begin();
        VANILLA[i] = (v / 1_000_000L) * 1_000_000L;
        CPU[i] = (float) ((FrameTimeline.submit() - FrameTimeline.begin()) / 1e6);
        GPU[i] = (float) (GpuTimer.lastGpuTime() / 1e6);
        YAW[i] = camYaw;
        ALLOC_KB[i] = allocKb();
        BEGIN[i] = FrameTimeline.begin();
        LAT_MS[i] = Float.NaN;
        CX[i] = camX;
        CY[i] = camY;
        CZ[i] = camZ;
        count++;
        pendingNow = 0;
        pendingOurs = 0;
    }

    /** Latency of an earlier frame arrives a few frames late from the GPU timer; attach it to that frame's row. */
    public static void onLatency(long beginNs, double latencyNs) {
        for (long k = count - 1; k >= Math.max(0, count - 16); k--) {
            int i = (int) (k % N);
            if (BEGIN[i] == beginNs) {
                LAT_MS[i] = (float) (latencyNs / 1e6);
                return;
            }
        }
    }

    public static void reset() {
        count = 0;
    }

    public record Stats(int frames, double fps, double low1, double low01, double cpuMs, double gpuMs,
                        double judderVanilla, double judderOurs, double presentCov, double allocKbPerFrame,
                        double latencyMs, double latencyP99Ms, Smoothness.Result smooth) {
    }

    /** Stats over the last {@code window} frames (at most N - 1). */
    public static Stats stats(int window) {
        int n = (int) Math.min(Math.min(window, N - 1), count - 1);
        if (n < 10) {
            return new Stats(Math.max(0, n), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, Smoothness.Result.EMPTY);
        }
        double[] d = new double[n];
        double sumD = 0;
        double errV = 0;
        double errO = 0;
        double cpu = 0;
        double gpu = 0;
        double alloc = 0;
        double[] lat = new double[n];
        int nl = 0;
        for (int k = 0; k < n; k++) {
            long idx = count - n + k;
            int i = (int) (idx % N);
            int j = (int) ((idx - 1) % N);
            double di = PRESENT[i] - PRESENT[j];
            d[k] = di;
            sumD += di;
            double sv = VANILLA[i] - VANILLA[j];
            double so = OURS[i] - OURS[j];
            errV += (sv - di) * (sv - di);
            errO += (so - di) * (so - di);
            cpu += CPU[i];
            gpu += GPU[i];
            alloc += ALLOC_KB[i];
            if (!Float.isNaN(LAT_MS[i])) {
                lat[nl++] = LAT_MS[i];
            }
        }
        double mean = sumD / n;
        double var = 0;
        for (double x : d) {
            var += (x - mean) * (x - mean);
        }
        double[] sorted = d.clone();
        Arrays.sort(sorted);
        return new Stats(n, 1e9 / mean, 1e9 / worstMean(sorted, 0.01), 1e9 / worstMean(sorted, 0.001),
                cpu / n, gpu / n,
                Math.sqrt(errV / n) / mean, Math.sqrt(errO / n) / mean, Math.sqrt(var / n) / mean, alloc / n,
                nl == 0 ? 0 : mean(lat, nl), nl == 0 ? 0 : pct(lat, nl, 0.99), Smoothness.of(d, n));
    }

    private static double mean(double[] a, int n) {
        double s = 0;
        for (int i = 0; i < n; i++) {
            s += a[i];
        }
        return s / n;
    }

    private static double pct(double[] a, int n, double q) {
        double[] c = Arrays.copyOf(a, n);
        Arrays.sort(c);
        return c[Math.min(n - 1, (int) (n * q))];
    }

    private static double worstMean(double[] sortedAsc, double frac) {
        int k = Math.max(1, (int) Math.round(sortedAsc.length * frac));
        double s = 0;
        for (int i = sortedAsc.length - k; i < sortedAsc.length; i++) {
            s += sortedAsc[i];
        }
        return s / k;
    }

    /** CSV of the retained frames: present_ns, ours_ns, vanilla_ns, cpu_ms, gpu_ms, yaw, x, y, z, alloc_kb, latency_ms. */
    public static Path dump(Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        int n = (int) Math.min(N, count);
        try (Writer w = Files.newBufferedWriter(file)) {
            w.write("present_ns,ours_ns,vanilla_ns,cpu_ms,gpu_ms,yaw,x,y,z,alloc_kb,latency_ms\n");
            for (int k = 0; k < n; k++) {
                int i = (int) ((count - n + k) % N);
                w.write(PRESENT[i] + "," + OURS[i] + "," + VANILLA[i] + "," + CPU[i] + "," + GPU[i] + ","
                        + YAW[i] + "," + CX[i] + "," + CY[i] + "," + CZ[i] + "," + ALLOC_KB[i] + "," + LAT_MS[i] + "\n");
            }
        }
        return file;
    }
}
