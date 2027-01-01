package ee.vance.antimatter.frame;

import ee.vance.antimatter.early.FpsCap;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;

import java.util.Arrays;

/**
 * Swaps each paced frame at a fixed offset from its slot.
 *
 * <p>With a frame cap and no VSync, the image appears when the swap happens, so a frame that took 2.1 ms and one
 * that took 2.9 ms show up 0.8 ms apart from where their motion says they should. Motion is sampled on the slot grid
 * (MotionClock PACED), so the fix is to put the swap on a grid too: wait until slot + L, where L is the 90th
 * percentile of recent CPU frame cost plus a small margin, measured on this machine. Slower frames swap at once.
 * Cost: on average (p90 - median) of extra latency, typically well under a millisecond at high refresh.
 * Off when VSync is on: the display's vblank already provides the grid.
 */
public final class PresentLock {
    private static final int W = 64;
    private static final long[] COST = new long[W];
    private static final long[] SCRATCH = new long[W];
    private static int n;
    private static long lockNs;
    private static long waits;
    private static long waitedNs;
    /** Frames the lock looked at (a cap the player chose, VSync off, a paced world frame); 0 when uncapped. */
    private static long engaged;
    /** Ceiling of the lock as a share of the measured frame interval. */
    static final double MAX_SHARE = 0.9;

    private PresentLock() {
    }

    /**
     * Just before the swap of a frame. Engages only under a cap the player chose: a world is open (vanilla caps menus
     * without a world at 60 by itself, and those frames gain nothing from waiting, only input latency), the frame limit
     * is below Unlimited (260, where vanilla never calls the limiter), VSync is off, and the limiter woke this frame on
     * its grid. Anything else returns before reading a clock or touching state.
     */
    public static void beforeSwap(long now, boolean vsync) {
        if (!Feature.PRESENT_LOCK.on() || vsync || !Metronome.pacedThisFrame() || ee.vance.antimatter.fg.FgPresenter.running()) {
            return; // uncapped: the limiter never ran, so no frame is ever paced (frame generation times its own presents)
        }
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.level == null || !FpsCap.limits(mc.options.framerateLimit().get())) {
                return;
            }
            long slot = Metronome.lastDeadline();
            long cost = now - slot;
            if (cost < 0) {
                return;
            }
            engaged++;
            COST[n++ % W] = cost;
            if (n >= 16) {
                int k = Math.min(n, W);
                long[] sorted = SCRATCH;
                System.arraycopy(COST, 0, sorted, 0, k);
                Arrays.sort(sorted, 0, k);
                long p90 = sorted[(int) (k * 0.9)];
                // The cap's slot, not the measured interval: on a machine below the cap the interval is longer, and a
                // lock beyond the slot would hold frames past it (a lower frame rate by the back door).
                double period = Metronome.period() > 0 ? Math.min(Metronome.period(), FrameTimeline.interval()) : FrameTimeline.interval();
                // Up to 90% of the slot: a machine that just makes the cap (costs near the slot) is exactly the one
                // whose swaps wobble most; with a 75% ceiling most of its frames swapped late and unlocked.
                lockNs = Math.min(p90 + 200_000L, (long) (period * MAX_SHARE));
                long target = slot + lockNs;
                if (now < target) {
                    long t0 = System.nanoTime();
                    Waiter.until(target, null);
                    waits++;
                    waitedNs += System.nanoTime() - t0;
                }
            }
        } catch (Throwable t) {
            Guard.fail(Feature.PRESENT_LOCK, t);
        }
    }

    public static double lockMs() {
        return lockNs / 1e6;
    }

    public static long engaged() {
        return engaged;
    }

    public static long waits() {
        return waits;
    }

    public static double avgWaitMs() {
        return waits == 0 ? 0 : waitedNs / 1e6 / waits;
    }
}
