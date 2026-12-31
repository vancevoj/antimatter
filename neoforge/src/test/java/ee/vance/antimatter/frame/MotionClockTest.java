package ee.vance.antimatter.frame;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A VSync display: images appear on the vblank grid. Each frame starts when the previous swap returns, samples
 * motion, takes a random CPU cost (30 to 90% of the refresh interval, a busy modded frame), and is shown at the next
 * vblank. Judder = RMS(motion step - display step) / display step. Vanilla samples a millisecond clock at frame start.
 */
class MotionClockTest {
    record R(double vanilla, double ours) {
    }

    static R run(double hz, double costLo, double costHi, long seed) {
        FrameTimeline.reset();
        MotionClock.resetForTest();
        MotionClock.setVsync(true);
        Random rnd = new Random(seed);
        long period = (long) (1e9 / hz);
        long t = 1_000_000_000L + 123_456L;
        long prevPresent = 0;
        long prevOurs = 0;
        long prevVan = 0;
        double errO = 0;
        double errV = 0;
        int n = 0;
        for (int k = 0; k < 3000; k++) {
            long begin = t + 20_000; // swap returned, small loop overhead
            FrameTimeline.onBegin(begin);
            long sampleAt = begin + 50_000 + rnd.nextInt(300_000); // progress tasks before advanceTime vary a little
            long ours = MotionClock.sample(sampleAt);
            long van = (sampleAt / 1_000_000L) * 1_000_000L;
            long cost = (long) (period * (costLo + rnd.nextDouble() * (costHi - costLo)));
            long submit = begin + cost;
            FrameTimeline.onSubmit(submit);
            long present = ((submit / period) + 1) * period; // next vblank
            FrameTimeline.onPresent(present + 30_000);
            if (k > 300 && prevPresent != 0) {
                double d = present - prevPresent;
                errO += Math.pow((ours - prevOurs) - d, 2);
                errV += Math.pow((van - prevVan) - d, 2);
                n++;
            }
            prevPresent = present;
            prevOurs = ours;
            prevVan = van;
            t = present + 30_000;
        }
        return new R(Math.sqrt(errV / n) / period, Math.sqrt(errO / n) / period);
    }

    @Test
    void vsync240Busy() {
        R r = run(240, 0.3, 0.9, 1);
        System.out.printf("VSync 240 Hz, busy frames: vanilla %.1f%%, Antimatter %.1f%%%n", r.vanilla * 100, r.ours * 100);
        assertTrue(r.ours < r.vanilla / 3, "at least 3x less judder");
        assertTrue(r.ours < 0.03);
    }

    @Test
    void vsync144Busy() {
        R r = run(144, 0.3, 0.9, 2);
        System.out.printf("VSync 144 Hz, busy frames: vanilla %.1f%%, Antimatter %.1f%%%n", r.vanilla * 100, r.ours * 100);
        assertTrue(r.ours < r.vanilla / 3);
    }

    @Test
    void vsync240SomeMisses() {
        R r = run(240, 0.5, 1.3, 4);
        System.out.printf("VSync 240 Hz, frames sometimes miss a vblank: vanilla %.1f%%, Antimatter %.1f%%%n", r.vanilla * 100, r.ours * 100);
        assertTrue(r.ours <= r.vanilla * 1.05, "never worse than vanilla");
    }

    @Test
    void vsync60Light() {
        R r = run(60, 0.1, 0.4, 3);
        System.out.printf("VSync 60 Hz, light frames: vanilla %.1f%%, Antimatter %.1f%%%n", r.vanilla * 100, r.ours * 100);
        assertTrue(r.ours <= r.vanilla);
    }
}
