package ee.vance.antimatter.probe;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SmoothnessTest {
    private static double[] steady(int n, double ms) {
        double[] d = new double[n];
        java.util.Arrays.fill(d, ms * 1e6);
        return d;
    }

    @Test
    void evenFramesHaveNoStutters() {
        Smoothness.Result r = Smoothness.of(steady(3600, 16.667), 3600);
        assertEquals(16.667, r.p50Ms(), 1e-6);
        assertEquals(16.667, r.p999Ms(), 1e-6);
        assertEquals(0, r.over15(), 0);
        assertEquals(0, r.stutters());
    }

    @Test
    void hitchesCountOncePerEvent() {
        double[] d = steady(3600, 16.667); // one minute of 16.667 ms frames
        d[1000] = 100e6;
        d[2000] = 80e6;
        d[2001] = 90e6; // two slow frames in a row: one stutter
        d[3000] = 20e6; // 1.2x: not a stutter, not over 1.5x
        Smoothness.Result r = Smoothness.of(d, d.length);
        assertEquals(2, r.stutters());
        assertEquals(3.0 / 3600, r.over15(), 1e-9);
        assertEquals(2.0 / ((3600 * 16.667 + 100 + 80 + 90 + 20 - 4 * 16.667) / 60e3), r.stuttersPerMin(), 1e-6);
    }

    @Test
    void smallSpikesAtHighRatesAreNotStutters() {
        double[] d = steady(2400, 4.0); // 4 ms frames
        d[500] = 7.5e6; // 1.9x
        d[900] = 8.5e6; // 2.1x but only 4.5 ms over: counts
        d[1300] = 7.9e6; // under 2x
        Smoothness.Result r = Smoothness.of(d, d.length);
        assertEquals(1, r.stutters());
    }

    @Test
    void percentilesAreNearestRank() {
        double[] d = new double[1000];
        for (int i = 0; i < d.length; i++) {
            d[i] = (i + 1) * 1e6;
        }
        Smoothness.Result r = Smoothness.of(d, d.length);
        assertEquals(500, r.p50Ms(), 1e-9);
        assertEquals(990, r.p99Ms(), 1e-9);
        assertEquals(999, r.p999Ms(), 1e-9);
    }
}
