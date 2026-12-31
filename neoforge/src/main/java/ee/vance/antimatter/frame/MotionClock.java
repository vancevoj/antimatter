package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Feature;

/**
 * Chooses the instant a frame's motion is sampled at (partial tick, interpolated positions, camera).
 *
 * <p>Smooth motion needs that instant to advance by exactly one display interval per shown frame. Vanilla samples
 * a millisecond clock at CPU frame start, so the step wobbles with clock quantization and with how long the previous
 * frame took. Here the instant is taken from whichever cadence actually governs the display:
 * <ol>
 *   <li>PACED: our limiter woke this frame on its fixed grid, so the grid deadline is the cadence.</li>
 *   <li>GRID: presents land on a regular grid (VSync, VRR at a steady rate), so the predicted present minus the
 *       measured pipeline latency is the cadence. Average latency equals vanilla's; only the jitter goes.</li>
 *   <li>NOW: nothing regular to lock to, so plain nanosecond time (still removes the millisecond error).</li>
 * </ol>
 * The result is clamped near the real time and never runs backwards. World state is never extrapolated past the
 * next tick: partial tick stays in [0, 1) because the residual math is unchanged.
 */
public final class MotionClock {
    public static final int MODE_NOW = 0;
    public static final int MODE_PACED = 1;
    public static final int MODE_GRID = 2;

    private static long last;
    private static int mode;
    private static boolean vsync;
    private static long tickShifts;

    // Regularity of present intervals: EMA of |interval - average| / average.
    private static double jitter = 1.0;
    private static long seenPresent;

    private MotionClock() {
    }

    /** Whether swaps wait for the display (set each frame from the video options). */
    public static void setVsync(boolean on) {
        vsync = on;
    }

    public static long sample(long now) {
        long t = now;
        mode = MODE_NOW;
        updateJitter();
        if (Feature.MSF_CLOCK.on() && FrameTimeline.ready()) {
            double interval = FrameTimeline.interval();
            double candidate;
            int m;
            if (Metronome.pacedThisFrame()) {
                candidate = Metronome.lastDeadline();
                m = MODE_PACED;
            } else if (vsync && jitter < 0.08) {
                candidate = FrameTimeline.lastPresent() + interval - FrameTimeline.pipeLatency();
                m = MODE_GRID;
            } else {
                candidate = now;
                m = MODE_NOW;
            }
            double lo = now - 1.5 * interval - 2_000_000.0;
            double hi = now + 0.5 * interval;
            if (candidate >= lo && candidate <= hi) {
                t = (long) candidate;
                mode = m;
            }
        }
        if (t < last) {
            t = last;
        }
        last = t;
        return t;
    }

    private static void updateJitter() {
        long p = FrameTimeline.lastPresent();
        if (p == seenPresent || !FrameTimeline.ready()) {
            return;
        }
        seenPresent = p;
        double avg = FrameTimeline.interval();
        double dev = Math.abs(FrameTimeline.lastInterval() - avg) / Math.max(1.0, avg);
        jitter += 0.1 * (Math.min(1.0, dev) - jitter);
    }

    /**
     * This frame will run a client tick, so it will reach the screen later than a plain frame by about the extra cost
     * of a tick frame (measured). Sample motion that much later, so the picture matches the moment it is shown.
     * PACED: shown at slot + max(lock, tick cost) instead of slot + lock. NOW: shown at begin + tick cost instead of
     * begin + plain cost. GRID (VSync): the vblank decides; only a tick frame predicted to miss its vblank shifts by
     * one refresh.
     */
    public static long shiftForTick(long t, long now) {
        if (!Feature.MSF_CLOCK.on() || FrameTimeline.tickCost() == 0 || FrameTimeline.plainCost() == 0) {
            return t;
        }
        if (mode == MODE_GRID) {
            // VSync: a tick frame that will not make its vblank is shown one refresh later.
            double interval = FrameTimeline.interval();
            double since = now - FrameTimeline.lastPresent();
            if (since + FrameTimeline.tickCost() > 1.05 * interval && since + FrameTimeline.plainCost() < interval) {
                long shifted = t + (long) interval;
                last = shifted;
                tickShifts++;
                return shifted;
            }
            return t;
        }
        double base = mode == MODE_PACED ? Math.max(PresentLock.lockMs() * 1e6, FrameTimeline.plainCost()) : FrameTimeline.plainCost();
        double shift = FrameTimeline.tickCost() - base;
        if (shift <= 50_000.0) {
            return t;
        }
        shift = Math.min(shift, 50_000_000.0);
        long shifted = t + (long) shift;
        last = shifted;
        tickShifts++;
        return shifted;
    }

    public static long tickShifts() {
        return tickShifts;
    }

    /** The motion instant chosen for the current frame (System.nanoTime epoch). */
    public static long lastSample() {
        return last;
    }

    public static String modeName() {
        return switch (mode) {
            case MODE_PACED -> "paced";
            case MODE_GRID -> "present grid";
            default -> "ns clock";
        };
    }

    /** Tests only. */
    static void resetForTest() {
        last = 0;
        vsync = false;
        mode = MODE_NOW;
        jitter = 1.0;
        seenPresent = 0;
    }

    public static double presentJitter() {
        return jitter;
    }
}
