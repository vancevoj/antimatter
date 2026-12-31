package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Feature;

/**
 * frame.tickSpread: a frame that holds a game tick is longer than its neighbours, and those frames make the 1% low. What the
 * tick only does for the eye (the next picture of every moving texture) waits for the frame after it. Render thread only.
 */
public final class TickSpread {
    private static Runnable waiting;
    private static boolean fresh;

    private TickSpread() {
    }

    /** True: the work is done in the next frame without a tick. Never more than one waits: with a tick in every frame it runs one frame late. */
    public static boolean later(Runnable work) {
        if (!Feature.TICK_SPREAD.on()) return false;
        run();
        waiting = work;
        fresh = true;
        return true;
    }

    /** Every frame, before the drawing. */
    public static void frame() {
        if (fresh) fresh = false;
        else run();
    }

    private static void run() {
        Runnable r = waiting;
        if (r == null) return;
        waiting = null;
        r.run();
    }
}
