package ee.vance.antimatter.hud;

import java.util.Arrays;

/** Rolling frame samples for an open Performance HUD. One peak per tenth of a second keeps short spikes visible. */
final class FrameHistory {
    static final int BARS = ee.vance.antimatter.early.Glow.BARS;
    static final long SLICE = 100_000_000L;
    private final long[] peaks = new long[BARS], sums = new long[BARS];
    private final int[] counts = new int[BARS];
    private final long[] intervals = new long[4096];
    private int newest;
    private long end;
    private int index, size;

    void add(long time, long dt) {
        if (dt <= 0) {
            return;
        }
        if (end == 0 || time - end >= BARS * SLICE) {
            Arrays.fill(peaks, 0);
            Arrays.fill(counts, 0);
            Arrays.fill(sums, 0);
            end = time + SLICE;
        }
        while (time >= end) {
            end += SLICE;
            newest = (newest + 1) % BARS;
            peaks[newest] = sums[newest] = counts[newest] = 0;
        }
        sums[newest] += dt;
        counts[newest]++;
        peaks[newest] = Math.max(peaks[newest], dt);
        intervals[index] = dt;
        index = (index + 1) % intervals.length;
        size = Math.min(size + 1, intervals.length);
    }

    long peak(int age) {
        return peaks[(newest + BARS - age) % BARS];
    }

    /** The mean frame of the last second. */
    long mean() {
        long sum = 0;
        int n = 0;
        for (int age = 0; age < 10; age++) {
            int at = (newest + BARS - age) % BARS;
            sum += sums[at];
            n += counts[at];
        }
        return n == 0 ? 1 : Math.max(1, sum / n);
    }

    /**
     * What the graph is measured by: the longest frame of a usual tenth of a second. Every tenth has a tick or two in it, whose
     * frames take several times as long as the others when there are a thousand a second; that is not a hitch.
     */
    long usualPeak() {
        long[] p = Arrays.stream(peaks).filter(v -> v > 0).sorted().toArray();
        return p.length == 0 ? 1 : p[p.length / 2];
    }

    /** Twice the usual, and long enough for somebody to notice. */
    static boolean slow(long peak, long usual) {
        return peak > 2 * usual && peak - usual > 2_000_000L;
    }

    /** At least 100 frames for 1% lows on slow devices, otherwise 5 seconds or 4096 intervals. */
    long[] snapshot() {
        long elapsed = 0;
        int n = 0;
        while (n < size && (n < 100 || elapsed < 5_000_000_000L)) {
            elapsed += intervals[(index + intervals.length - 1 - n++) % intervals.length];
        }
        long[] copy = new long[n];
        int tail = Math.min(index, n);
        System.arraycopy(intervals, index - tail, copy, 0, tail);
        System.arraycopy(intervals, intervals.length - (n - tail), copy, tail, n - tail);
        return copy;
    }
}
