package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Uncapped, no VSync (VRR or tearing): a frame is shown when it is done. Plain frames cost about 2 ms; every 50 ms
 * a frame also runs the client tick and costs 6 ms more (a modpack tick). Judder = RMS(motion step - display step)
 * over the mean display step.
 */
class TickAwareTest {
    static double run(boolean tickAware, long seed) {
        Config.setFeature(Feature.MSF_CLOCK, tickAware);
        FrameTimeline.reset();
        MotionClock.resetForTest();
        Random rnd = new Random(seed);
        long t = 1_000_000_000L;
        long prevShown = 0;
        long prevSample = 0;
        long lastTickIndex = -1;
        double err = 0;
        double sumD = 0;
        int n = 0;
        for (int k = 0; k < 4000; k++) {
            long begin = t;
            FrameTimeline.onBegin(begin);
            long sample = MotionClock.sample(begin + 30_000);
            long tickIndex = sample / 50_000_000L;
            boolean ticks = lastTickIndex >= 0 && tickIndex != lastTickIndex;
            if (ticks) {
                sample = MotionClock.shiftForTick(sample, begin);
                tickIndex = sample / 50_000_000L;
            }
            lastTickIndex = tickIndex;
            FrameTimeline.onTicks(ticks ? 1 : 0);
            long cost = 1_800_000L + rnd.nextInt(400_000) + (ticks ? 6_000_000L : 0);
            long submit = begin + cost;
            FrameTimeline.onSubmit(submit);
            long shown = submit + 100_000;
            FrameTimeline.onPresent(shown);
            if (k > 500) {
                double d = shown - prevShown;
                double s = sample - prevSample;
                err += (s - d) * (s - d);
                sumD += d;
                n++;
            }
            prevShown = shown;
            prevSample = sample;
            t = shown + 20_000;
        }
        Config.setFeature(Feature.MSF_CLOCK, true);
        return Math.sqrt(err / n) / (sumD / n);
    }

    @Test
    void tickFramesShowTheRightMoment() {
        double off = run(false, 7);
        double on = run(true, 7);
        System.out.printf("Uncapped, 6 ms tick spikes: judder without tick awareness %.1f%%, with %.1f%%%n", off * 100, on * 100);
        assertTrue(on < off / 4, "tick-aware sampling should cut the judder around tick frames at least 4x");
    }
}
