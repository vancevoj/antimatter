package ee.vance.antimatter.drc;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Counters of the display-rate camera since the last reset: real and synthetic presents, camera updates actually
 * shown, mouse event to present latency, input age at present, skips with reasons, edge reveals, costs.
 * Render thread only.
 */
final class DrcStats {
    static long startNs = System.nanoTime();
    static long realPresents;
    static long syntheticPresents;
    static long cameraUpdates;
    static long splitFrames;
    static long stillFrames;
    static long latchedFrames;
    static double latchDegSum;
    static long framesWithPoints;
    static int maxPointsPerFrame;

    // Display intervals (present to present, real or synthetic), ms histogram 0..200 in 0.1 ms bins.
    static final Hist DISPLAY = new Hist();
    // Mouse event to first present that shows it.
    static final Hist LATENCY = new Hist();
    // Input age at present: present time minus the moment input was last read for that image.
    static final Hist AGE_REAL = new Hist();
    static final Hist AGE_SYNTH = new Hist();
    // Gaps between present point calls inside armed frames.
    static final Hist GAPS = new Hist();

    static double revealSum;
    static double revealMax;
    static long revealSamples;

    static long compositeNs;
    static long compositeCount;
    static long pointNs;
    static long pointCount;
    static long splitNs;
    static long splitCount;

    static final Map<String, Long> SKIPS = new LinkedHashMap<>();
    static final Map<String, Long> NOT_ARMED = new LinkedHashMap<>();

    private DrcStats() {
    }

    static void reset() {
        startNs = System.nanoTime();
        realPresents = syntheticPresents = cameraUpdates = splitFrames = stillFrames = latchedFrames = framesWithPoints = 0;
        maxPointsPerFrame = 0;
        latchDegSum = 0;
        DISPLAY.clear();
        LATENCY.clear();
        AGE_REAL.clear();
        AGE_SYNTH.clear();
        GAPS.clear();
        revealSum = revealMax = 0;
        revealSamples = 0;
        compositeNs = compositeCount = pointNs = pointCount = splitNs = splitCount = 0;
        SKIPS.clear();
        NOT_ARMED.clear();
    }

    static void skip(String why) {
        SKIPS.merge(why, 1L, Long::sum);
    }

    static void notArmed(String why) {
        NOT_ARMED.merge(why, 1L, Long::sum);
    }

    static void reveal(double f) {
        revealSum += f;
        revealMax = Math.max(revealMax, f);
        revealSamples++;
    }

    static double seconds() {
        return Math.max(1e-9, (System.nanoTime() - startNs) / 1e9);
    }

    static String top(Map<String, Long> m, int n) {
        if (m.isEmpty()) {
            return "none";
        }
        StringBuilder sb = new StringBuilder();
        m.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue(), a.getValue())).limit(n).forEach(e -> {
            if (!sb.isEmpty()) {
                sb.append(", ");
            }
            sb.append(e.getKey()).append(' ').append(e.getValue());
        });
        return sb.toString();
    }

    /** Millisecond histogram with 0.05 ms bins up to 400 ms, plus exact sum for the mean. */
    static final class Hist {
        private static final double BIN = 0.05;
        private final long[] bins = new long[8001];
        long n;
        double sum;
        double max;

        void add(double ms) {
            if (!(ms >= 0)) {
                return;
            }
            int b = (int) Math.min(bins.length - 1, ms / BIN);
            bins[b]++;
            n++;
            sum += ms;
            max = Math.max(max, ms);
        }

        void addNs(long ns) {
            add(ns / 1e6);
        }

        double mean() {
            return n == 0 ? 0 : sum / n;
        }

        double pct(double q) {
            if (n == 0) {
                return 0;
            }
            long want = (long) Math.ceil(q * n);
            long acc = 0;
            for (int i = 0; i < bins.length; i++) {
                acc += bins[i];
                if (acc >= want) {
                    return (i + 0.5) * BIN;
                }
            }
            return max;
        }

        void clear() {
            Arrays.fill(bins, 0);
            n = 0;
            sum = 0;
            max = 0;
        }

        String line() {
            return n == 0 ? "no samples" : String.format(Locale.ROOT, "avg %.2f, p50 %.2f, p99 %.2f, max %.2f ms (%d)",
                    mean(), pct(0.5), pct(0.99), max, n);
        }
    }
}
