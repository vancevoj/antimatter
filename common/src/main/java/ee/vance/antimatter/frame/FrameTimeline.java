package ee.vance.antimatter.frame;

/**
 * The measured frame clock everything else reads. Render thread only.
 *
 * <p>Marks per frame: begin (runTick head, after any fence wait), sample (motion time chosen), submit (just before
 * the swap), present (swap returned). From these it keeps slow averages of the present interval and of the
 * pipeline latency (present minus begin). No hardware assumptions: everything is measured on this machine.
 */
public final class FrameTimeline {
    private static long frameIndex;
    private static long begin;
    private static long submit;
    private static long lastPresent;
    private static long prevPresent;
    private static long lastPoll;

    private static double emaInterval;
    private static double emaPipe;
    private static double emaCpu;
    private static double emaPlainCost;
    private static double emaTickCost;
    private static int frameTicks;
    private static int presents;

    /** Whoever measures every frame (the benchmark). Null at any other time. */
    public static java.util.function.LongConsumer watcher;
    /** Whoever wants to know how long the processor worked on every frame (Best Graphics). */
    public static volatile java.util.function.LongConsumer worker;

    private FrameTimeline() {
    }

    public static void onBegin(long now) {
        begin = now;
        frameIndex++;
        frameTicks = 0;
    }

    /** How many client ticks this frame runs (known right after the timer advances). */
    public static void onTicks(int ticks) {
        frameTicks = ticks;
    }

    public static void onSubmit(long now) {
        submit = now;
        double cpu = now - begin;
        java.util.function.LongConsumer w = worker;
        if (w != null) w.accept((long) cpu);
        emaCpu = emaCpu == 0 ? cpu : emaCpu + 0.05 * (cpu - emaCpu);
        if (frameTicks > 0) {
            emaTickCost = emaTickCost == 0 ? cpu : emaTickCost + 0.1 * (cpu - emaTickCost);
        } else {
            emaPlainCost = emaPlainCost == 0 ? cpu : emaPlainCost + 0.05 * (cpu - emaPlainCost);
        }
    }

    public static void onPresent(long now) {
        ee.vance.antimatter.boot.MenuFrames.onPresent(now);
        prevPresent = lastPresent;
        lastPresent = now;
        lastPoll = now;
        presents++;
        if (presents >= 2) {
            double interval = now - prevPresent;
            if (watcher != null) watcher.accept((long) interval);
            if (emaInterval == 0) {
                emaInterval = interval;
            } else {
                // A hitch should not drag the cadence estimate: clamp the sample to [0.5x, 2x].
                double clamped = Math.max(0.5 * emaInterval, Math.min(2.0 * emaInterval, interval));
                emaInterval += 0.2 * (clamped - emaInterval);
            }
            double pipe = now - begin;
            if (emaPipe == 0) {
                emaPipe = pipe;
            } else {
                double clamped = Math.max(0.25 * emaPipe, Math.min(4.0 * emaPipe, pipe));
                emaPipe += 0.02 * (clamped - emaPipe);
            }
        }
    }

    public static void onPoll(long now) {
        lastPoll = now;
    }

    public static boolean ready() {
        return presents >= 8;
    }

    public static long frameIndex() {
        return frameIndex;
    }

    public static long begin() {
        return begin;
    }

    public static long submit() {
        return submit;
    }

    public static long lastPresent() {
        return lastPresent;
    }

    /** Last measured present to present interval in ns. */
    public static double lastInterval() {
        return presents >= 2 ? lastPresent - prevPresent : 0;
    }

    public static long lastPoll() {
        return lastPoll;
    }

    /** Average present to present interval in ns (the display cadence actually achieved). */
    public static double interval() {
        return emaInterval;
    }

    /** Average begin to present in ns. */
    public static double pipeLatency() {
        return emaPipe;
    }

    /** Average CPU cost of frames that run no client tick, in ns. */
    public static double plainCost() {
        return emaPlainCost;
    }

    /** Average CPU cost of frames that run at least one client tick, in ns. */
    public static double tickCost() {
        return emaTickCost;
    }

    /** Average CPU time from begin to submit in ns. */
    public static double cpuTime() {
        return emaCpu;
    }

    public static void reset() {
        presents = 0;
        emaInterval = 0;
        emaPipe = 0;
    }
}
