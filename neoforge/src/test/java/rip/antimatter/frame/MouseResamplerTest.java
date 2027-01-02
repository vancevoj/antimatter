package rip.antimatter.frame;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Constant hand speed, a mouse at some report rate, frames at some display rate. Vanilla turns the camera by whatever
 * arrived before each frame; the resampler should turn it by the same amount every frame and lose nothing.
 */
class MouseResamplerTest {
    static final double SPEED = 1600.0 / 1e9; // counts per ns (1,600 counts/s)

    record Result(double vanillaCov, double vanillaFrozen, double ourCov, double ourFrozen, double vanillaSum, double ourSum) {
    }

    /**
     * @param mouseHz report rate
     * @param fps     frame rate
     * @param batched true: reports are stamped at the frame's poll (worst case); false: at arrival (limiter waits in GLFW)
     */
    static Result run(double mouseHz, double fps, boolean batched, MouseResampler.Mode mode) {
        MouseResampler r = new MouseResampler();
        r.setMode(mode);
        long rep = (long) (1e9 / mouseHz);
        long frame = (long) (1e9 / fps);
        long phase = 1_234_567L; // arbitrary offset between mouse and display clocks
        long nextReport = phase;
        double sentPos = 0;
        List<Double> van = new ArrayList<>();
        List<Double> ours = new ArrayList<>();
        double vanillaAcc = 0;
        double vanSum = 0;
        double ourSum = 0;
        int frames = 2000;
        for (int k = 1; k <= frames; k++) {
            long t = k * frame;
            // Reports that arrived during the last frame interval.
            while (nextReport <= t) {
                double pos = SPEED * nextReport;
                double d = pos - sentPos;
                sentPos = pos;
                long stamp = batched ? t : nextReport;
                r.add(stamp, d, 0, frame);
                vanillaAcc += d;
                nextReport += rep;
            }
            double v = vanillaAcc;
            vanillaAcc = 0;
            double o = r.take(t)[0];
            if (k > 200) { // after warm-up
                van.add(v);
                ours.add(o);
                vanSum += v;
                ourSum += o;
            }
        }
        // Conservation over the whole run (tail drained).
        double total = 0;
        return new Result(cov(van), frozen(van), cov(ours), frozen(ours), vanSum, ourSum);
    }

    static double cov(List<Double> xs) {
        double m = xs.stream().mapToDouble(d -> d).average().orElse(0);
        double v = xs.stream().mapToDouble(d -> (d - m) * (d - m)).average().orElse(0);
        return Math.sqrt(v) / m;
    }

    static double frozen(List<Double> xs) {
        return xs.stream().filter(d -> d == 0).count() / (double) xs.size();
    }

    /** A server sees how far a player turns. In Minecraft that is always a whole number of mouse counts, and some servers set back who turns by less. */
    @Test
    void aViewTurnsInWholeCounts() {
        java.util.Random random = new java.util.Random(23);
        for (double mouseHz : new double[]{125, 500, 1000, 8000}) {
            for (double fps : new double[]{55, 60, 144, 240, 700}) {
                MouseResampler r = new MouseResampler();
                r.setMode(MouseResampler.Mode.ALWAYS);
                long rep = (long) (1e9 / mouseHz), frame = (long) (1e9 / fps), next = 1_234_567L;
                double sentX = 0, sentY = 0, gotX = 0, gotY = 0;
                for (int k = 1; k <= 4000; k++) {
                    long t = k * frame;
                    for (; next <= t && k < 3900; next += rep) {
                        int x = random.nextInt(7) - 2, y = random.nextInt(3) - 1;
                        r.add(next, x, y, frame);
                        sentX += x;
                        sentY += y;
                    }
                    double[] d = r.take(t);
                    assertEquals(Math.rint(d[0]), d[0], 0.0);
                    assertEquals(Math.rint(d[1]), d[1], 0.0);
                    gotX += d[0];
                    gotY += d[1];
                }
                assertEquals(sentX, gotX, 0.0, mouseHz + " " + fps);
                assertEquals(sentY, gotY, 0.0, mouseHz + " " + fps);
            }
        }
    }

    @Test
    void slowMouseHighRefreshArrivalStamps() {
        Result res = run(125, 240, false, MouseResampler.Mode.AUTO);
        System.out.printf("125 Hz mouse, 240 Hz, arrival stamps: vanilla CoV %.1f%% frozen %.0f%%, resampled CoV %.1f%% frozen %.0f%%%n",
                res.vanillaCov * 100, res.vanillaFrozen * 100, res.ourCov * 100, res.ourFrozen * 100);
        assertTrue(res.vanillaFrozen > 0.3, "vanilla should freeze on many frames");
        assertEquals(0.0, res.ourFrozen, 1e-9);
        assertTrue(res.ourCov < 0.05, "resampled step CoV should be under 5%");
        assertEquals(res.vanillaSum, res.ourSum, res.vanillaSum * 0.01, "counts are conserved");
    }

    @Test
    void slowMouseHighRefreshBatchStamps() {
        Result res = run(125, 240, true, MouseResampler.Mode.AUTO);
        System.out.printf("125 Hz mouse, 240 Hz, poll stamps: vanilla CoV %.1f%% frozen %.0f%%, resampled CoV %.1f%% frozen %.0f%%%n",
                res.vanillaCov * 100, res.vanillaFrozen * 100, res.ourCov * 100, res.ourFrozen * 100);
        assertTrue(res.ourCov < res.vanillaCov / 3, "resampling should cut judder at least 3x even with poll stamps");
        assertEquals(0.0, res.ourFrozen, 1e-9);
    }

    @Test
    void slowMouse144() {
        Result res = run(125, 144, false, MouseResampler.Mode.AUTO);
        System.out.printf("125 Hz mouse, 144 Hz: vanilla CoV %.1f%% frozen %.0f%%, resampled CoV %.1f%% frozen %.0f%%%n",
                res.vanillaCov * 100, res.vanillaFrozen * 100, res.ourCov * 100, res.ourFrozen * 100);
        assertTrue(res.ourCov < res.vanillaCov / 3);
    }

    @Test
    void fastMouseAuto() {
        Result res = run(1000, 240, true, MouseResampler.Mode.AUTO);
        System.out.printf("1000 Hz mouse, 240 Hz, auto, poll stamps: vanilla CoV %.1f%%, ours %.1f%%%n", res.vanillaCov * 100, res.ourCov * 100);
        assertTrue(res.ourCov < res.vanillaCov / 3);
    }

    @Test
    void slowRefreshFastMousePassThrough() {
        Result res = run(250, 30, false, MouseResampler.Mode.AUTO);
        System.out.printf("250 Hz mouse, 30 Hz, auto: vanilla CoV %.1f%%, ours %.1f%%%n", res.vanillaCov * 100, res.ourCov * 100);
        assertEquals(res.vanillaCov, res.ourCov, 1e-9, "8 reports per frame: no resampling, no added latency");
    }

    @Test
    void fastMouseAlways() {
        Result res = run(1000, 240, false, MouseResampler.Mode.ALWAYS);
        System.out.printf("1000 Hz mouse, 240 Hz, always: vanilla CoV %.1f%%, ours %.1f%%%n", res.vanillaCov * 100, res.ourCov * 100);
        assertTrue(res.ourCov <= res.vanillaCov);
    }

    @Test
    void flushDeliversEverything() {
        MouseResampler r = new MouseResampler();
        r.setMode(MouseResampler.Mode.ALWAYS);
        double sent = 0;
        for (int i = 0; i < 20; i++) {
            r.add(i * 8_000_000L, 3.0, -1.0, 4_166_666);
            sent += 3.0;
        }
        double got = r.take(100_000_000L)[0];
        got += r.flush()[0];
        assertEquals(sent, got, 1e-9);
    }
}
