package ee.vance.antimatter.scale;

import java.util.Arrays;

/**
 * Adaptive Auto for plain rendering on integrated graphics. The scaled path has a fixed cost (a second target, the
 * upscale), so with cheap frames full resolution is the fastest choice, while with expensive frames (high resolution,
 * Fancy graphics) a reduced scale clearly helps. Auto therefore starts at 100 percent and lowers the scale to the device
 * table value only while the frame is GPU bound and expensive, and returns to 100 percent once frames are cheap again.
 *
 * <p>The rule ({@link #want}): at 100 percent, the median GPU frame time of the last {@link #WINDOW} timed frames above
 * the threshold (default {@link #DEFAULT_THRESHOLD_MS}, roughly 144 frames per second) while the GPU is the limit (GPU
 * time above {@link #BOUND_RATIO} times the CPU frame time, and the frame not held back by a limiter or VSync) lowers the
 * scale. At the reduced scale, a full resolution estimate (scaled GPU time divided by the pixel fraction, times
 * {@link #CONSERVATIVE}) below {@link #RETURN_FRACTION} of the threshold returns to 100 percent. Either wish must hold
 * for {@link #SUSTAIN_NS} on every evaluation, changes are at least {@link #COOLDOWN_NS} apart (doubled up to
 * {@link #MAX_COOLDOWN_NS} when a change follows the previous one within twice the cooldown), none happens in the first
 * {@link #SETTLE_NS} after joining a world or a resize, and none while frozen (a screenshot or the Benchmark).
 *
 * <p>The same rule serves Auto for shader packs: there the high scale is the device table value
 * (50 percent on integrated graphics) instead of 100, the reduced one {@link #PACK_FLOOR} (40), and the threshold about
 * 60 frames per second. Because a pack has work that does not scale with pixels (the shadow pass, vertex work), the
 * pack rule may estimate the high scale time from the ratio it measured at its last lowering ({@link #useRatio}), clamped
 * between 1 (no gain) and the pixel ratio, instead of the pixel ratio alone; without such a measurement it uses the
 * pixel ratio. The plain instance never uses the ratio, so plain rendering decides exactly as before.
 *
 * <p>Free of Minecraft and GL state: time and measurements come in as arguments (tests).
 */
final class AdaptiveScale {
    /** About 144 frames per second of GPU time at full resolution. */
    static final double DEFAULT_THRESHOLD_MS = 1000.0 / 144.0;
    /** Back to full resolution when the estimated full resolution GPU time is below this share of the threshold. */
    static final double RETURN_FRACTION = 0.7;
    /** Scaled time over pixel fraction already overestimates (vertex work does not scale); this adds a margin on top. */
    static final double CONSERVATIVE = 1.1;
    /** GPU bound: GPU frame time above this multiple of the CPU frame time. */
    static final double BOUND_RATIO = 1.15;
    static final int WINDOW = 16;
    static final int MIN_SAMPLES = 12;
    /** One frame in this many is timed on the GPU while adaptive Auto is in use. */
    static final int SAMPLE_EVERY = 10;
    static final long SECOND = 1_000_000_000L;
    static final long COOLDOWN_NS = 10 * SECOND;
    static final long SETTLE_NS = 15 * SECOND;
    static final long SUSTAIN_NS = 3 * SECOND;
    /** Upper bound of the cooldown after repeated quick changes (back-off, so the scale cannot keep flipping). */
    static final long MAX_COOLDOWN_NS = 160 * SECOND;
    /** Shader packs: the lowest scale adaptive Auto ever uses. */
    static final int PACK_FLOOR = 40;
    /** Shader packs: about 60 frames per second of GPU time at the table scale. */
    static final double PACK_THRESHOLD_MS = 1000.0 / 60.0;
    /**
     * Ratio rule only: a measured gain under this (pack terrain is largely geometry bound, so the lower scale can buy
     * almost nothing) returns to the high scale, and no lowering follows for {@link #NO_GAIN_HOLD_NS}.
     */
    static final double NO_GAIN_RATIO = 1.05;
    static final long NO_GAIN_HOLD_NS = 120 * SECOND;

    enum Want { STAY, LOWER, RAISE }

    private final double[] ring = new double[WINDOW];
    private final double[] sorted = new double[WINDOW];
    private int count, head;
    private int percent = 100;
    /** The scale Auto returns to (100 for plain rendering, the table value for shader packs). */
    private int high = 100;
    private boolean lowered;
    private final boolean useRatio;
    /** Median at the high scale when it last lowered, and the measured high over reduced ratio (NaN: none yet). */
    private double lowerFromMs;
    private double ratio = Double.NaN;
    private long noLowerUntil = Long.MIN_VALUE;
    private long noGainReturns;
    private long settleUntil;
    private long lastChange = Long.MIN_VALUE / 2;
    private long cooldown = COOLDOWN_NS;
    private long wantSince = -1;
    private Want wanting = Want.STAY;
    private double lastMedianMs;

    /** Plain rendering: high scale 100, pixel ratio estimate only. */
    AdaptiveScale() {
        this(false);
    }

    private AdaptiveScale(boolean useRatio) {
        this.useRatio = useRatio;
    }

    /** Shader packs: the high scale follows the table, and the return estimate may use the measured ratio. */
    static AdaptiveScale forPacks(boolean useRatio) {
        return new AdaptiveScale(useRatio);
    }

    /**
     * The decision rule. {@code current} is the scale in use (100 or {@code reduced}), {@code gpuMs} the smoothed GPU
     * frame time at that scale, {@code cpuMs} the smoothed CPU frame time, {@code capped} whether a frame limiter or
     * VSync holds the frame back (the GPU then has headroom).
     */
    static Want want(int current, int reduced, double gpuMs, double cpuMs, boolean capped, double thresholdMs) {
        return want(current, 100, reduced, gpuMs, cpuMs, capped, thresholdMs, Double.NaN);
    }

    /**
     * As {@link #want(int, int, double, double, boolean, double)} between {@code high} and {@code reduced}. With a finite
     * {@code ratio} (measured high over reduced GPU time) the return estimate uses it, clamped to 1 and the pixel ratio.
     */
    static Want want(int current, int high, int reduced, double gpuMs, double cpuMs, boolean capped, double thresholdMs, double ratio) {
        if (reduced >= high || gpuMs <= 0 || thresholdMs <= 0) return current >= high ? Want.STAY : Want.RAISE;
        if (current >= high) {
            boolean gpuBound = !capped && gpuMs > BOUND_RATIO * cpuMs;
            return gpuBound && gpuMs > thresholdMs ? Want.LOWER : Want.STAY;
        }
        return estimateMs(gpuMs, current, high, ratio) < RETURN_FRACTION * thresholdMs ? Want.RAISE : Want.STAY;
    }

    /** Estimated GPU time at full resolution from the time at {@code percent} (conservative: an overestimate). */
    static double fullEstimateMs(double scaledMs, int percent) {
        return estimateMs(scaledMs, percent, 100, Double.NaN);
    }

    /**
     * Estimated GPU time at {@code high} from the time at {@code percent}: the pixel ratio, or a finite measured
     * {@code ratio} clamped between 1 and the pixel ratio, times {@link #CONSERVATIVE}.
     */
    static double estimateMs(double scaledMs, int percent, int high, double ratio) {
        if (!Double.isFinite(ratio)) {
            // the pixel ratio, in the plain rule's own operation order (at high 100 the same doubles as before)
            double f = RenderScale.factor(percent), h = RenderScale.factor(high);
            return scaledMs * CONSERVATIVE * (h * h) / (f * f);
        }
        return scaledMs * CONSERVATIVE * Math.max(1.0, Math.min(pixelRatio(percent, high), ratio));
    }

    /** Pixels at {@code high} over pixels at {@code percent}. */
    static double pixelRatio(int percent, int high) {
        double f = RenderScale.factor(percent), h = RenderScale.factor(high);
        return h * h / (f * f);
    }

    int percent() {
        return percent;
    }

    boolean lowered() {
        return lowered;
    }

    /** The measured high over reduced GPU time ratio of the last lowering (NaN: none). */
    double ratio() {
        return ratio;
    }

    /** Returns because the measured gain was too small (ratio rule). */
    long noGainReturns() {
        return noGainReturns;
    }

    int samples() {
        return count;
    }

    double medianMs() {
        return lastMedianMs;
    }

    /** A world was joined: back to full resolution, no change for the settle time. */
    void join(long now) {
        percent = high;
        lowered = false;
        noLowerUntil = Long.MIN_VALUE;
        forgetRatio();
        cooldown = COOLDOWN_NS;
        lastChange = Long.MIN_VALUE / 2;
        hold(now);
    }

    /** The window was resized (or adaptive Auto came back into use): new samples, no change for the settle time. */
    void hold(long now) {
        clear();
        forgetRatio();
        settleUntil = now + SETTLE_NS;
    }

    /** One GPU frame time in ms, measured at the current scale. */
    void sample(double gpuMs) {
        if (!(gpuMs > 0) || gpuMs > 1000) return;
        ring[head] = gpuMs;
        head = (head + 1) % WINDOW;
        if (count < WINDOW) count++;
    }

    /**
     * Evaluates the rule; returns the scale to use from now on. {@code reduced} is the device table value. Sustain,
     * cooldown, settle time and freezing apply here.
     */
    int update(long now, int reduced, double cpuMs, boolean capped, boolean frozen, double thresholdMs) {
        return update(now, 100, reduced, cpuMs, capped, frozen, thresholdMs);
    }

    /** As {@link #update(long, int, double, boolean, boolean, double)} between {@code high} and {@code reduced}. */
    int update(long now, int high, int reduced, double cpuMs, boolean capped, boolean frozen, double thresholdMs) {
        if (high != this.high) {
            this.high = high;
            if (!lowered && percent != high) {
                percent = high; // the high value moved (display class): the samples measured the old scale
                clear();
                forgetRatio();
            }
        }
        if (reduced >= high) {
            percent = high;
            lowered = false;
            wantSince = -1;
            return percent;
        }
        if (lowered && percent != reduced) {
            percent = reduced; // the table value moved (display class): the samples measured the old scale
            clear();
            forgetRatio();
        }
        if (frozen || now < settleUntil || count < MIN_SAMPLES) {
            wantSince = -1;
            return percent;
        }
        lastMedianMs = median();
        if (useRatio && lowered && Double.isNaN(ratio) && lowerFromMs > 0) {
            ratio = Math.max(1.0, Math.min(pixelRatio(reduced, high), lowerFromMs / lastMedianMs)); // first window at the reduced scale
        }
        Want w = want(percent, high, reduced, lastMedianMs, cpuMs, capped, thresholdMs, useRatio ? ratio : Double.NaN);
        boolean noGain = useRatio && lowered && Double.isFinite(ratio) && ratio < NO_GAIN_RATIO;
        if (noGain) w = Want.RAISE;
        if (w == Want.LOWER && now < noLowerUntil) w = Want.STAY;
        if (w == Want.STAY) {
            wantSince = -1;
            return percent;
        }
        if (wantSince < 0 || w != wanting) {
            wantSince = now;
            wanting = w;
        }
        if (now - wantSince < SUSTAIN_NS || now - lastChange < cooldown) return percent;
        lowered = w == Want.LOWER;
        percent = lowered ? reduced : high;
        if (noGain) {
            noLowerUntil = now + NO_GAIN_HOLD_NS;
            noGainReturns++;
        }
        forgetRatio();
        if (lowered) lowerFromMs = lastMedianMs;
        cooldown = nextCooldown(cooldown, now - lastChange);
        lastChange = now;
        wantSince = -1;
        clear();
        return percent;
    }

    /**
     * Back-off: a change that follows the previous one within twice the cooldown doubles the cooldown (up to
     * {@link #MAX_COOLDOWN_NS}); a longer quiet time brings it back to {@link #COOLDOWN_NS}.
     */
    static long nextCooldown(long cooldown, long sinceLastChange) {
        return sinceLastChange < 2 * cooldown ? Math.min(2 * cooldown, MAX_COOLDOWN_NS) : COOLDOWN_NS;
    }

    long cooldownNs() {
        return cooldown;
    }

    private void forgetRatio() {
        lowerFromMs = 0;
        ratio = Double.NaN;
    }

    private void clear() {
        count = 0;
        head = 0;
        wantSince = -1;
    }

    private double median() {
        System.arraycopy(ring, 0, sorted, 0, count);
        Arrays.sort(sorted, 0, count);
        return count % 2 == 1 ? sorted[count / 2] : (sorted[count / 2 - 1] + sorted[count / 2]) / 2;
    }

    /** Whether frame number {@code n} is GPU timed for adaptive Auto. */
    static boolean timed(long n) {
        return n % SAMPLE_EVERY == 0;
    }
}
