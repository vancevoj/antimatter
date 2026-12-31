package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.GpuDevice;
import ee.vance.antimatter.gpu.TimerPool;
import ee.vance.antimatter.probe.Watch;

/**
 * GPU frame time and real latency from timestamp queries (GL 3.3 / ARB_timer_query, every vendor and macOS). Results
 * are read a few frames late. Uses glQueryCounter, so it never collides with vanilla's
 * GL_TIME_ELAPSED profiler.
 *
 * <p>Per frame it yields:
 * <ul>
 *   <li>GPU span: first to last command of the frame on the GPU.</li>
 *   <li>Latency: from the CPU frame begin (when input and motion were sampled) to the GPU finishing the frame, using
 *       a GPU to CPU clock offset calibrated with glGetInteger64(GL_TIMESTAMP). Scanout comes on top; it is the same
 *       for every config, so differences are real.</li>
 *   <li>GPU idle gap: time the GPU sat idle before the frame's first command (it was starved by the CPU).</li>
 * </ul>
 * This is how features know whether this machine is GPU-bound or CPU-bound right now, instead of guessing from the
 * GPU name.
 *
 * <p>Through the GPU layer: one {@link TimerPool} of 2 x RING slots (begin = 2k, end = 2k + 1), the same GL calls as
 * before. On 26.x the timestamps are scaled by the device's timestamp period and the CPU clock calibration needs
 * another source; without it only the latency line is missing.
 */
public final class GpuTimer {
    private static final int RING = 6;
    private static final boolean SYNC_TRIM = ee.vance.antimatter.core.Feature.SYNC_TRIM.on();
    private static TimerPool pool;
    private static GpuDevice device;
    private static TimerRing queries;
    private static final long[] CPU_BEGIN = new long[RING];
    private static final long[] SAMPLE_FRAME = new long[RING];
    private static long previousFrame;
    private static boolean supported;
    private static boolean init;
    private static double emaGpu;
    private static double lastGpu;
    private static double emaLatency;
    private static double lastGap;
    private static double emaGap;
    private static long prevEndGpu;
    private static long offset; // cpu ns minus gpu ns
    private static boolean calibrated;
    private static int sinceCalibration;
    private static long collected;
    private static long lastSampleFrame;

    private GpuTimer() {
    }

    private static boolean ensure() {
        if (!init) {
            init = true;
            device = Gpu.device();
            supported = device.caps().timestamps;
            if (supported) {
                pool = device.createTimerPool(2 * RING);
                queries = new TimerRing(pool, index -> device.encoder().writeTimestamp(pool, index),
                        GpuTimer::collect, SYNC_TRIM);
            }
        }
        return supported;
    }

    private static void calibrate() {
        // GL time "now" (all prior commands have reached the GPU, not necessarily run) against CPU time now.
        long c0 = System.nanoTime();
        long g = device.gpuTimeNs();
        long c1 = System.nanoTime();
        long off = (c0 + c1) / 2 - g;
        offset = calibrated ? offset + (off - offset) / 4 : off;
        calibrated = true;
        sinceCalibration = 0;
    }

    public static void onBegin() {
        if (!Feature.PROBE.on()) {
            return;
        }
        try {
            if (!ensure()) {
                return;
            }
            // Only the latency probe needs a synchronous GPU clock reading. Frame duration uses two GPU stamps.
            boolean latency = !SYNC_TRIM || Watch.on();
            if (latency && device.caps().timestampNow && (!calibrated || ++sinceCalibration >= 240)) {
                calibrate();
            }
            int slot = queries.begin();
            if (slot >= 0) {
                CPU_BEGIN[slot] = latency ? FrameTimeline.begin() : 0;
                SAMPLE_FRAME[slot] = FrameTimeline.frameIndex();
            }
        } catch (Throwable t) {
            Guard.fail(Feature.PROBE, t);
        }
    }

    public static void onSubmit() {
        if (!Feature.PROBE.on() || !supported) {
            return;
        }
        try {
            queries.submit();
        } catch (Throwable t) {
            Guard.fail(Feature.PROBE, t);
        }
    }

    private static void collect(int slot) {
        long b = pool.valueNs(2 * slot);
        long e = pool.valueNs(2 * slot + 1);
        collected++;
        double ns = e - b;
        if (ns > 0 && ns < 1e9) {
            lastGpu = ns;
            lastSampleFrame = SAMPLE_FRAME[slot];
            emaGpu = emaGpu == 0 ? ns : emaGpu + 0.05 * (ns - emaGpu);
        }
        // A skipped timer pair can contain a whole frame of GPU work. Do not count that work as GPU idle.
        if (prevEndGpu != 0 && (!SYNC_TRIM || SAMPLE_FRAME[slot] == previousFrame + 1)) {
            double gap = Math.max(0, b - prevEndGpu);
            if (gap < 1e9) {
                lastGap = gap;
                emaGap = emaGap + 0.05 * (gap - emaGap);
            }
        }
        previousFrame = SAMPLE_FRAME[slot];
        prevEndGpu = e;
        if (calibrated && CPU_BEGIN[slot] != 0) {
            double lat = (e + offset) - CPU_BEGIN[slot];
            if (lat > 0 && lat < 2e9) {
                emaLatency = emaLatency == 0 ? lat : emaLatency + 0.05 * (lat - emaLatency);
                ee.vance.antimatter.probe.Probe.onLatency(CPU_BEGIN[slot], lat);
            }
        }
    }

    /** Average GPU span of a frame in ns (0 when unsupported). */
    public static double gpuTime() {
        return emaGpu;
    }

    public static double lastGpuTime() {
        return lastGpu;
    }

    /** Average GPU idle time before a frame's first command, in ns. */
    public static double idleGap() {
        return emaGap;
    }

    public static double lastIdleGap() {
        return lastGap;
    }

    public static long collected() {
        return collected;
    }

    /** The frame index ({@link FrameTimeline#frameIndex()}) of the last valid sample, the one {@link #lastGpuTime()} holds. */
    public static long lastSampleFrame() {
        return lastSampleFrame;
    }

    /** Whether the timer support has been looked up (a timed frame ran); {@link #supported()} is final from then on. */
    public static boolean checked() {
        return init;
    }

    public static boolean supported() {
        return supported;
    }
}
