package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Feature;

/**
 * The smart frame budget. Turns three measurements of this machine, right now, into two answers:
 * <ol>
 *   <li>How much deferrable work (uploads, frees) the render thread may do this frame without making the frame
 *       later than it would have been anyway ({@link #budgetNs()}).</li>
 *   <li>What limits the frame: the GPU, the CPU, or nothing (a cap or VSync) ({@link #verdict()}).</li>
 * </ol>
 *
 * <p>Inputs, all measured, never looked up by GPU name:
 * <ul>
 *   <li>CPU time of the frame (begin to submit), minus the deferrable work we chose to run in it.</li>
 *   <li>GPU time of the frame from timer queries ({@link GpuTimer}), when the driver has them.</li>
 *   <li>Idle time of the render thread: from the swap returning to the next frame starting (limiter sleep,
 *       GPU fence wait), plus the swap itself when VSync is on (waiting for the display).</li>
 * </ul>
 * Idle time is real slack: work done there does not move the next present. A swap without VSync is not counted
 * as slack, because on some drivers (software rasterizers, tile renderers) the swap is where the GPU work runs,
 * so CPU work added before it still delays the frame. That keeps the estimate safe on every driver without
 * knowing which one it is.
 *
 * <p>Render thread only. Cheap: a few multiplies per frame.
 */
public final class Governor {
    public enum Verdict { WARMING, IDLE, GPU_BOUND, CPU_BOUND, BALANCED }

    private static final double MIN_FLOOR_NS = 250_000;
    private static final double MAX_FLOOR_NS = 1_000_000;

    private static long beginNs;
    private static long submitNs;
    private static long presentNs;
    private static long frames;

    private static double baseCpu;
    private static double cpuDev;
    private static double idle;
    private static double interval;

    private static long spent;
    private static long budget;
    private static Verdict verdict = Verdict.WARMING;

    /** Set from outside each frame: is VSync on (then the swap wait counts as slack). */
    public static volatile boolean vsync;

    private Governor() {
    }

    /** Frame begin, after any fence wait. {@code now} is the same instant FrameTimeline uses. */
    public static void beginFrame(long now) {
        if (presentNs != 0 && submitNs != 0 && beginNs != 0) {
            // The previous frame is complete: learn from it.
            double cpu = Math.max(0, (submitNs - beginNs) - spent);
            double gap = Math.max(0, now - presentNs);
            double swap = Math.max(0, presentNs - submitNs);
            double idleNow = gap + (vsync ? swap : 0);
            double iv = now - beginNs;
            if (frames == 0) {
                baseCpu = cpu;
                idle = idleNow;
                interval = iv;
            } else {
                // A hitch must not drag the steady estimate: clamp each sample to [0.5x, 3x] of the average.
                double c = clampRel(cpu, baseCpu);
                cpuDev += 0.05 * (Math.abs(c - baseCpu) - cpuDev);
                baseCpu += 0.05 * (c - baseCpu);
                // Less idle is believed at once (safety), more idle slowly (it must prove itself).
                idle += (idleNow < idle ? 0.5 : 0.05) * (idleNow - idle);
                interval += 0.1 * (clampRel(iv, interval) - interval);
            }
            frames++;
        }
        beginNs = now;
        submitNs = 0;
        presentNs = 0;
        spent = 0;
        budget = computeBudget();
        verdict = computeVerdict();
    }

    public static void onSubmit(long now) {
        submitNs = now;
    }

    public static void onPresent(long now) {
        presentNs = now;
    }

    private static double clampRel(double v, double avg) {
        if (avg <= 0) {
            return v;
        }
        return Math.max(0.5 * avg, Math.min(3.0 * avg, v));
    }

    private static long computeBudget() {
        if (frames < 8) {
            return (long) MIN_FLOOR_NS;
        }
        double floor = floorNs();
        // Safety: the CPU frame wobbles; keep twice its mean deviation plus 5% of the frame in reserve.
        double safety = 2.0 * cpuDev + 0.05 * interval;
        double slack = idle - safety;
        // Never hand out more than half a frame, whatever the measurement says.
        return (long) Math.max(floor, Math.min(slack, 0.5 * interval));
    }

    private static Verdict computeVerdict() {
        if (frames < 8 || interval <= 0) {
            return Verdict.WARMING;
        }
        double gpu = GpuTimer.supported() ? GpuTimer.gpuTime() : 0;
        double busiest = Math.max(baseCpu, gpu);
        if (idle > 0.15 * interval && busiest < 0.85 * interval) {
            return Verdict.IDLE;
        }
        if (gpu > 0 && gpu > 1.1 * baseCpu) {
            return Verdict.GPU_BOUND;
        }
        if (gpu > 0 && baseCpu > 1.1 * gpu) {
            return Verdict.CPU_BOUND;
        }
        if (gpu == 0) {
            // No timers: a render thread that is busy most of the frame is the limit.
            return baseCpu > 0.7 * interval ? Verdict.CPU_BOUND : Verdict.BALANCED;
        }
        return Verdict.BALANCED;
    }

    /** The minimum deferrable work every frame gets, so background work always progresses. */
    public static long floorNs() {
        return (long) Math.max(MIN_FLOOR_NS, Math.min(MAX_FLOOR_NS, 0.05 * interval));
    }

    /** Deferrable work allowed in this frame, in ns. */
    public static long budgetNs() {
        return Feature.GOVERNOR.on() ? budget : (long) MIN_FLOOR_NS;
    }

    /** What is left of this frame's budget. */
    public static long remainingNs() {
        return budgetNs() - spent;
    }

    /** A consumer reports deferrable work it ran this frame (excluded from the CPU estimate). */
    public static void charge(long ns) {
        spent += ns;
    }

    public static Verdict verdict() {
        return verdict;
    }

    public static double cpuNs() {
        return baseCpu;
    }

    public static double intervalNs() {
        return interval;
    }

    public static String line() {
        return String.format("Governor: %s, cpu %.2f ms, gpu %.2f ms, idle %.2f ms of %.2f, budget %.2f ms",
                verdict.name().toLowerCase().replace('_', '-'), baseCpu / 1e6, GpuTimer.gpuTime() / 1e6, idle / 1e6,
                interval / 1e6, budgetNs() / 1e6);
    }
}
