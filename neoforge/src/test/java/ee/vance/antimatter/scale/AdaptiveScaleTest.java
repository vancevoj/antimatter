package ee.vance.antimatter.scale;

import org.junit.jupiter.api.Test;

import static ee.vance.antimatter.scale.AdaptiveScale.Want.LOWER;
import static ee.vance.antimatter.scale.AdaptiveScale.Want.RAISE;
import static ee.vance.antimatter.scale.AdaptiveScale.Want.STAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdaptiveScaleTest {
    private static final double T = AdaptiveScale.DEFAULT_THRESHOLD_MS;
    private static final long S = AdaptiveScale.SECOND;

    // ---------------------------------------------------------------- the rule

    @Test
    void cheapFramesStayAtFullResolution() {
        // 1600x900 Fast near 400 frames per second: about 2.5 ms of GPU time
        assertEquals(STAY, AdaptiveScale.want(100, 75, 2.5, 1.0, false, T));
    }

    @Test
    void expensiveGpuBoundFramesLower() {
        assertEquals(LOWER, AdaptiveScale.want(100, 75, 12.0, 5.0, false, T));
    }

    @Test
    void expensiveButCpuBoundFramesStay() {
        assertEquals(STAY, AdaptiveScale.want(100, 75, 12.0, 11.0, false, T));
        assertEquals(STAY, AdaptiveScale.want(100, 75, 12.0, 15.0, false, T));
    }

    @Test
    void cappedFramesStay() {
        assertEquals(STAY, AdaptiveScale.want(100, 75, 12.0, 3.0, true, T));
    }

    @Test
    void returnsWhenTheFullResolutionEstimateIsCheap() {
        // 75 percent is 0.5625 of the pixels: 2.0 ms scaled estimates 2.0 * 1.1 / 0.5625 = 3.9 ms, under 0.7 * 6.94
        assertEquals(RAISE, AdaptiveScale.want(75, 75, 2.0, 1.0, false, T));
        // 4.0 ms scaled estimates 7.8 ms: stays reduced
        assertEquals(STAY, AdaptiveScale.want(75, 75, 4.0, 1.0, false, T));
    }

    @Test
    void reducedStaysEvenWhenCpuBoundWhileTheEstimateIsExpensive() {
        assertEquals(STAY, AdaptiveScale.want(75, 75, 5.0, 20.0, true, T));
    }

    @Test
    void hysteresisBandHasNoWish() {
        // between the return line and the threshold neither direction is wanted at either scale
        for (double full = 0.75 * T; full < T; full += 0.1) {
            assertEquals(STAY, AdaptiveScale.want(100, 75, full, 1.0, false, T), "full " + full);
            double scaled = full * 0.5625; // ideal pixel scaling
            assertEquals(STAY, AdaptiveScale.want(75, 75, scaled, 1.0, false, T), "scaled " + scaled);
        }
    }

    @Test
    void estimateIsAnOverestimate() {
        assertTrue(AdaptiveScale.fullEstimateMs(3.0, 75) > 3.0 / 0.5625);
        assertTrue(AdaptiveScale.fullEstimateMs(3.0, 50) > 3.0 / 0.25);
    }

    @Test
    void discreteTableNeverLowers() {
        assertEquals(STAY, AdaptiveScale.want(100, 100, 30.0, 1.0, false, T));
    }

    // ---------------------------------------------------------------- timing rules

    private static void feed(AdaptiveScale a, double ms, int n) {
        for (int i = 0; i < n; i++) a.sample(ms);
    }

    /** Runs updates every 100 ms from {@code from} to {@code to} with a steady GPU time; returns the last percent. */
    private static int run(AdaptiveScale a, long from, long to, double gpuMs, boolean frozen) {
        int p = a.percent();
        for (long t = from; t <= to; t += S / 10) {
            a.sample(gpuMs);
            p = a.update(t, 75, 2.0, false, frozen, T);
        }
        return p;
    }

    @Test
    void startsAtFullResolutionAndSettlesAfterJoin() {
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        assertEquals(100, a.percent());
        assertEquals(100, run(a, 0, 14 * S, 12.0, false));
        // settle ends at 15 s, the wish must then hold for 3 s
        assertEquals(100, run(a, 14 * S + S / 10, 17 * S, 12.0, false));
        assertEquals(75, run(a, 17 * S + S / 10, 18 * S + S / 2, 12.0, false));
    }

    @Test
    void cooldownBetweenChanges() {
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        long t = 0;
        int p = 100;
        while (p == 100) {
            t += S / 10;
            a.sample(12.0);
            p = a.update(t, 75, 2.0, false, false, T);
        }
        long lowered = t;
        // frames become cheap at once: no return before 10 s after the change
        int q = 75;
        while (q == 75) {
            t += S / 10;
            a.sample(1.0);
            q = a.update(t, 75, 1.0, false, false, T);
        }
        assertTrue(t - lowered >= AdaptiveScale.COOLDOWN_NS, "returned after " + (t - lowered) / 1e9 + " s");
        assertEquals(100, q);
    }

    @Test
    void shortSpikeDoesNotSwitch() {
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        run(a, 0, 20 * S, 2.0, false);
        // two seconds of expensive frames (a sustained wish needs three)
        assertEquals(100, run(a, 20 * S, 22 * S, 12.0, false));
        assertEquals(100, run(a, 22 * S + S / 10, 40 * S, 2.0, false));
    }

    @Test
    void frozenNeverSwitches() {
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        assertEquals(100, run(a, 0, 60 * S, 12.0, true));
    }

    @Test
    void resizeHoldsAndClearsSamples() {
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        run(a, 0, 20 * S, 2.0, false);
        a.hold(20 * S);
        assertEquals(0, a.samples());
        assertEquals(100, run(a, 20 * S + S / 10, 34 * S, 12.0, false));
    }

    @Test
    void needsEnoughSamples() {
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        feed(a, 12.0, AdaptiveScale.MIN_SAMPLES - 1);
        for (long t = 16 * S; t < 40 * S; t += S / 10) {
            assertEquals(100, a.update(t, 75, 2.0, false, false, T));
        }
    }

    @Test
    void medianIgnoresHitches() {
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        for (long t = 0; t < 40 * S; t += S / 10) {
            a.sample(((t / (S / 10)) % 4 == 0) ? 50.0 : 2.0); // one hitch in four samples
            assertEquals(100, a.update(t, 75, 1.0, false, false, T));
        }
    }

    @Test
    void discreteTableStaysAtFullResolution() {
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        for (long t = 0; t < 40 * S; t += S / 10) {
            a.sample(30.0);
            assertEquals(100, a.update(t, 100, 1.0, false, false, T));
        }
    }

    @Test
    void joinReturnsToFullResolution() {
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        assertEquals(75, run(a, 0, 30 * S, 12.0, false));
        a.join(31 * S);
        assertEquals(100, a.percent());
    }

    @Test
    void cooldownBacksOffOnQuickChanges() {
        long c = AdaptiveScale.COOLDOWN_NS;
        assertEquals(2 * c, AdaptiveScale.nextCooldown(c, c + 3 * S));
        assertEquals(AdaptiveScale.MAX_COOLDOWN_NS, AdaptiveScale.nextCooldown(AdaptiveScale.MAX_COOLDOWN_NS, AdaptiveScale.MAX_COOLDOWN_NS + S));
        assertEquals(c, AdaptiveScale.nextCooldown(4 * c, 8 * c + S));
    }

    @Test
    void alternatingLoadCannotFlipQuickly() {
        // a scene that is expensive at full resolution and cheap enough at the reduced scale to return, forever
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        long last = -1;
        long minGapLate = Long.MAX_VALUE;
        int changes = 0;
        int p = 100;
        for (long t = 0; t < 1800 * S; t += S / 10) {
            a.sample(p == 100 ? 12.0 : 1.0);
            int q = a.update(t, 75, 1.0, false, false, T);
            if (q != p) {
                if (last >= 0) {
                    assertTrue(t - last >= AdaptiveScale.COOLDOWN_NS);
                    if (t > 600 * S) minGapLate = Math.min(minGapLate, t - last);
                }
                last = t;
                changes++;
                p = q;
            }
        }
        assertTrue(minGapLate >= AdaptiveScale.MAX_COOLDOWN_NS, "late gap " + minGapLate / 1e9 + " s");
        assertTrue(changes < 20, changes + " changes in 30 minutes");
    }

    @Test
    void joinResetsTheBackOff() {
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        int p = 100;
        for (long t = 0; t < 300 * S; t += S / 10) {
            a.sample(p == 100 ? 12.0 : 1.0);
            p = a.update(t, 75, 1.0, false, false, T);
        }
        assertTrue(a.cooldownNs() > AdaptiveScale.COOLDOWN_NS);
        a.join(301 * S);
        assertEquals(AdaptiveScale.COOLDOWN_NS, a.cooldownNs());
    }

    @Test
    void tableChangeDropsOldSamples() {
        AdaptiveScale a = new AdaptiveScale();
        a.join(0);
        assertEquals(75, run(a, 0, 30 * S, 12.0, false));
        assertEquals(66, a.update(31 * S, 66, 1.0, false, false, T));
        assertEquals(0, a.samples());
    }

    // ---------------------------------------------------------------- shader packs (50 and 40 percent)

    private static final double P = AdaptiveScale.PACK_THRESHOLD_MS;

    /** Pack updates every 100 ms, table 50, floor 40, steady GPU time. */
    private static int runPack(AdaptiveScale a, long from, long to, double gpuMs) {
        int p = a.percent();
        for (long t = from; t <= to; t += S / 10) {
            a.sample(gpuMs);
            p = a.update(t, 50, AdaptiveScale.PACK_FLOOR, 2.0, false, false, P);
        }
        return p;
    }

    /** As {@link #runPack} with a pack whose 40 percent frame costs {@code gain40} of its 50 percent frame. */
    private static int runPackScaled(AdaptiveScale a, long from, long to, double at50, double gain40) {
        int p = a.percent();
        for (long t = from; t <= to; t += S / 10) {
            a.sample(p == 50 ? at50 : at50 * gain40);
            p = a.update(t, 50, AdaptiveScale.PACK_FLOOR, 2.0, false, false, P);
        }
        return p;
    }

    private static AdaptiveScale lowered(boolean ratio, double at50) {
        AdaptiveScale a = AdaptiveScale.forPacks(ratio);
        a.update(0, 50, 40, 2.0, false, false, P); // learns the table value
        a.join(0);
        for (long t = 0; !a.lowered(); t += S / 10) {
            assertTrue(t < 30 * S, "never lowered");
            a.sample(at50);
            a.update(t, 50, 40, 2.0, false, false, P);
        }
        assertEquals(40, a.percent());
        return a;
    }

    @Test
    void packRuleLowersOnlyBelowSixtyFramesPerSecond() {
        assertEquals(STAY, AdaptiveScale.want(50, 50, 40, 15.0, 2.0, false, P, Double.NaN));
        assertEquals(LOWER, AdaptiveScale.want(50, 50, 40, 18.0, 2.0, false, P, Double.NaN));
        assertEquals(STAY, AdaptiveScale.want(50, 50, 40, 18.0, 17.0, false, P, Double.NaN)); // CPU bound
        assertEquals(STAY, AdaptiveScale.want(50, 50, 40, 18.0, 2.0, true, P, Double.NaN)); // capped
    }

    @Test
    void packPixelEstimateReturns() {
        // 40 over 50 percent is 0.64 of the pixels: 6.5 ms estimates 6.5 * 1.1 / 0.64 = 11.2 ms, under 0.7 * 16.7
        assertEquals(RAISE, AdaptiveScale.want(40, 50, 40, 6.5, 2.0, false, P, Double.NaN));
        assertEquals(STAY, AdaptiveScale.want(40, 50, 40, 8.0, 2.0, false, P, Double.NaN));
    }

    @Test
    void packRatioIsClampedToOneAndThePixelRatio() {
        double pixels = AdaptiveScale.pixelRatio(40, 50);
        assertEquals(1.5625, pixels, 1e-6);
        assertEquals(8.0 * 1.1 * pixels, AdaptiveScale.estimateMs(8.0, 40, 50, 9.0), 1e-9);
        assertEquals(8.0 * 1.1, AdaptiveScale.estimateMs(8.0, 40, 50, 0.5), 1e-9);
        assertEquals(8.0 * 1.1 * 1.25, AdaptiveScale.estimateMs(8.0, 40, 50, 1.25), 1e-9);
        // plain estimate unchanged by the generalization
        assertEquals(3.0 * 1.1 / 0.5625, AdaptiveScale.fullEstimateMs(3.0, 75), 1e-9);
    }

    @Test
    void packStartsAtTheTableValueAndLowersToTheFloor() {
        AdaptiveScale a = AdaptiveScale.forPacks(true);
        a.update(0, 50, 40, 2.0, false, false, P);
        a.join(0);
        assertEquals(50, a.percent());
        assertEquals(50, runPack(a, 0, 30 * S, 15.0)); // about 67 frames per second: stays
        assertEquals(40, runPackScaled(a, 30 * S, 60 * S, 20.0, 0.8));
        assertTrue(a.lowered());
    }

    @Test
    void packMeasuredRatioReturnsWherePixelsWouldNot() {
        // 20 ms at 50 percent, 16 ms at 40: the pack has work that does not scale, the ratio is 1.25
        AdaptiveScale a = lowered(true, 20.0);
        runPack(a, 30 * S, 45 * S, 16.0);
        assertEquals(1.25, a.ratio(), 1e-9);
        // 8 ms at 40 estimates 8 * 1.1 * 1.25 = 11.0 ms at 50: under 11.67, returns (pixels would say 13.75)
        assertEquals(50, runPack(a, 45 * S, 120 * S, 8.0));
        AdaptiveScale b = lowered(false, 20.0);
        runPack(b, 30 * S, 45 * S, 16.0);
        assertEquals(40, runPack(b, 45 * S, 120 * S, 8.0));
    }

    @Test
    void packNeverGoesBelowTheFloor() {
        AdaptiveScale a = lowered(true, 40.0);
        assertEquals(40, runPackScaled(a, 30 * S, 600 * S, 60.0, 0.8));
    }

    @Test
    void packTableChangeAtTheHighScaleFollows() {
        AdaptiveScale a = AdaptiveScale.forPacks(true);
        a.update(0, 50, 40, 2.0, false, false, P);
        a.join(0);
        assertEquals(75, a.update(S, 75, 40, 2.0, false, false, P));
        assertEquals(0, a.samples());
    }

    @Test
    void packFrozenAndSettleHold() {
        AdaptiveScale a = AdaptiveScale.forPacks(true);
        a.update(0, 50, 40, 2.0, false, false, P);
        a.join(0);
        for (long t = 0; t < 60 * S; t += S / 10) {
            a.sample(30.0);
            assertEquals(50, a.update(t, 50, 40, 2.0, false, true, P));
        }
        assertEquals(50, runPack(a, 60 * S, 60 * S + 2 * S, 30.0)); // sustain
    }

    @Test
    void packWithoutGainReturnsAndHoldsOff() {
        // 18 ms at 50 percent, 17.5 ms at 40: ratio 1.03, the lower scale buys nothing
        AdaptiveScale a = lowered(true, 18.0);
        long t = 0;
        int p = 40;
        for (t = 20 * S; p == 40 && t < 120 * S; t += S / 10) {
            a.sample(17.5);
            p = a.update(t, 50, 40, 2.0, false, false, P);
        }
        assertEquals(50, p);
        assertEquals(1, a.noGainReturns());
        long back = t;
        // still slow at 50: no new lowering inside the hold
        for (; t < back + AdaptiveScale.NO_GAIN_HOLD_NS - S; t += S / 10) {
            a.sample(18.0);
            assertEquals(50, a.update(t, 50, 40, 2.0, false, false, P));
        }
        // after the hold it may try again
        long end = t + 30 * S;
        while (a.percent() == 50 && t < end) {
            a.sample(18.0);
            a.update(t, 50, 40, 2.0, false, false, P);
            t += S / 10;
        }
        assertEquals(40, a.percent());
        // without the ratio rule the same scene stays lowered
        AdaptiveScale b = lowered(false, 18.0);
        assertEquals(40, runPack(b, 20 * S, 200 * S, 17.5));
    }

    @Test
    void plainEstimateIsTheOldFormulaBitForBit() {
        // the plain rule must decide exactly as 0.3.2c: same doubles as the old fullEstimateMs
        for (int p : RenderScale.STEPS) {
            for (double ms = 0.25; ms < 40; ms += 0.37) {
                float f = RenderScale.factor(p);
                double old = ms * AdaptiveScale.CONSERVATIVE / ((double) f * f);
                assertEquals(Double.doubleToLongBits(old), Double.doubleToLongBits(AdaptiveScale.fullEstimateMs(ms, p)));
            }
        }
    }
}
