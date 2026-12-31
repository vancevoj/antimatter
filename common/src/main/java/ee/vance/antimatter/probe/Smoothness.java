package ee.vance.antimatter.probe;

import java.util.Arrays;

/**
 * How even the frames are, not how many: frame time percentiles, the share of frames well over the median, and
 * stutters per minute. Computed on demand from a run of present to present intervals (never per frame).
 *
 * <p>A stutter is a frame that took more than twice the median of the 32 frames before it and at least 4 ms more
 * than that median (below 4 ms nobody sees it at any frame rate). Back to back slow frames are one stutter.
 */
public final class Smoothness {
    /** Frames that count as the local norm before a frame. */
    static final int LOCAL = 32;
    static final double STUTTER_RATIO = 2.0;
    static final double STUTTER_MIN_NS = 4_000_000.0;
    static final double OVER_RATIO = 1.5;

    public record Result(int frames, double p50Ms, double p99Ms, double p999Ms, double over15, int stutters, double stuttersPerMin) {
        public static final Result EMPTY = new Result(0, 0, 0, 0, 0, 0, 0);

        public String line() {
            return String.format(java.util.Locale.ROOT,
                    "Smoothness: frame time p50 %.2f ms, p99 %.2f ms, p99.9 %.2f ms, %.2f%% of frames over 1.5x the median, %.1f stutters per minute (%d)",
                    p50Ms, p99Ms, p999Ms, over15 * 100, stuttersPerMin, stutters);
        }
    }

    private Smoothness() {
    }

    /** {@code d} holds {@code n} intervals in ns, oldest first. */
    public static Result of(double[] d, int n) {
        if (n < 10) {
            return Result.EMPTY;
        }
        double[] sorted = Arrays.copyOf(d, n);
        Arrays.sort(sorted);
        double p50 = pct(sorted, 0.5);
        int over = 0;
        double total = 0;
        for (int i = 0; i < n; i++) {
            total += d[i];
            if (d[i] > OVER_RATIO * p50) {
                over++;
            }
        }
        int stutters = 0;
        boolean inStutter = false;
        double[] window = new double[LOCAL];
        double[] scratch = new double[LOCAL];
        int w = 0;
        for (int i = 0; i < n; i++) {
            boolean s = false;
            if (w >= 8) {
                int k = Math.min(w, LOCAL);
                System.arraycopy(window, 0, scratch, 0, k);
                Arrays.sort(scratch, 0, k);
                double ref = scratch[k / 2];
                s = d[i] > STUTTER_RATIO * ref && d[i] - ref >= STUTTER_MIN_NS;
            }
            if (s && !inStutter) {
                stutters++;
            }
            inStutter = s;
            window[w % LOCAL] = d[i];
            w++;
        }
        double minutes = total / 60e9;
        return new Result(n, p50 / 1e6, pct(sorted, 0.99) / 1e6, pct(sorted, 0.999) / 1e6, (double) over / n, stutters,
                minutes > 0 ? stutters / minutes : 0);
    }

    /** Nearest rank on an ascending array. */
    static double pct(double[] sorted, double q) {
        int i = (int) Math.ceil(q * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(sorted.length - 1, i))];
    }
}
