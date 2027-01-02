package rip.antimatter.bench;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The frames of one test. Every time counts for the average. The lows are the mean of the slowest frames, one in a hundred or in a
 * thousand. Frames are kept in steps of ten microseconds, so the memory stays the same at any frame rate.
 */
final class Samples {
    private static final int STEP = 10_000;
    /** Columns of the graph. */
    static final int SLOTS = 240;
    private final int[] counts = new int[25_000];
    private final long[] totals = new long[counts.length];
    /** Longer than a quarter of a second: few, and kept exactly. */
    private final List<Long> stalls = new ArrayList<>();
    private final long span;
    private final long[] longestIn = new long[SLOTS], sumIn = new long[SLOTS];
    private final int[] framesIn = new int[SLOTS];
    private int frames, over16, over33, over100;
    private long elapsed, longest;

    /** @param span how long the test is meant to take, in nanoseconds: the width of the graph */
    Samples(long span) {
        this.span = Math.max(1, span);
    }

    void add(long ns) {
        if (ns <= 0) return;
        int slot = (int) Math.min(SLOTS - 1, elapsed * SLOTS / span);
        longestIn[slot] = Math.max(longestIn[slot], ns);
        sumIn[slot] += ns;
        framesIn[slot]++;
        if (ns / STEP >= counts.length) stalls.add(ns);
        else {
            int at = (int) (ns / STEP);
            counts[at]++;
            totals[at] += ns;
        }
        frames++;
        elapsed += ns;
        longest = Math.max(longest, ns);
        if (ns > 1_000_000_000 / 60) over16++;
        if (ns > 1_000_000_000 / 30) over33++;
        if (ns > 100_000_000) over100++;
    }

    /** Another stretch of the same test, behind what is here already. */
    void append(Samples s) {
        for (int i = 0; i < SLOTS; i++) {
            if (s.framesIn[i] == 0) continue;
            int slot = (int) Math.min(SLOTS - 1, (elapsed + (i + .5) * s.span / SLOTS) * SLOTS / span);
            longestIn[slot] = Math.max(longestIn[slot], s.longestIn[i]);
            sumIn[slot] += s.sumIn[i];
            framesIn[slot] += s.framesIn[i];
        }
        for (int i = 0; i < counts.length; i++) {
            counts[i] += s.counts[i];
            totals[i] += s.totals[i];
        }
        stalls.addAll(s.stalls);
        frames += s.frames;
        elapsed += s.elapsed;
        longest = Math.max(longest, s.longest);
        over16 += s.over16;
        over33 += s.over33;
        over100 += s.over100;
    }

    int frames() {
        return frames;
    }

    long nanos() {
        return elapsed;
    }

    long longest() {
        return longest;
    }

    double average() {
        return elapsed == 0 ? 0 : 1e9 * frames / elapsed;
    }

    /** Frame rate of the slowest frame in every {@code of}. */
    double low(int of) {
        int count = Math.max(1, frames / of), remaining = Math.min(count, frames);
        if (remaining == 0) return 0;
        double sum = 0;
        stalls.sort(Collections.reverseOrder());
        for (long ns : stalls) {
            sum += ns;
            if (--remaining == 0) break;
        }
        for (int i = counts.length - 1; i >= 0 && remaining > 0; i--) {
            if (counts[i] == 0) continue;
            int take = Math.min(counts[i], remaining);
            sum += totals[i] * ((double) take / counts[i]);
            remaining -= take;
        }
        return sum > 0 ? 1e9 * count / sum : 0;
    }

    /** Milliseconds of the mean frame of every column, 0 where nothing was measured. */
    float[] usual() {
        float[] out = new float[SLOTS];
        for (int i = 0; i < SLOTS; i++) if (framesIn[i] > 0) out[i] = (float) (sumIn[i] / (double) framesIn[i] / 1e6);
        return out;
    }

    /** Milliseconds of the longest frame of every column. */
    float[] peaks() {
        float[] out = new float[SLOTS];
        for (int i = 0; i < SLOTS; i++) out[i] = (float) (longestIn[i] / 1e6);
        return out;
    }

    /** As the site reads it. */
    Map<String, Object> values() {
        TreeMap<String, Object> out = new TreeMap<String, Object>();
        out.put("frames", frames);
        out.put("seconds", round(elapsed / 1e9));
        out.put("fps", round(average()));
        out.put("low1", round(low(100)));
        out.put("low01", round(low(1000)));
        out.put("worstMs", round(longest / 1e6));
        out.put("over16", over16);
        out.put("over33", over33);
        out.put("over100", over100);
        return out;
    }

    static double round(double n) {
        return Math.round(n * 1000) / 1000.0;
    }
}
