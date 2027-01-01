package ee.vance.antimatter.frame;

import ee.vance.antimatter.early.FpsCap;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

/**
 * Frame limiter on a fixed grid. Replaces vanilla's {@code RenderSystem.limitDisplayFPS}, which re-anchors on every
 * wake (late wakes accumulate) and waits in GLFW with millisecond-ish precision.
 *
 * <ul>
 *   <li>Deadlines advance by exactly one period; after a real overrun the grid re-anchors once.</li>
 *   <li>The coarse part of the wait runs inside {@code glfwWaitEventsTimeout}, so input events are delivered (and
 *       timestamped) the moment they arrive instead of piling up until the next frame.</li>
 *   <li>The fine part sleeps with the measured OS oversleep and spins only for the last sliver ({@link Waiter}).</li>
 * </ul>
 */
public final class Metronome {
    private static long period;
    private static long next;
    private static long lastDeadline;
    private static boolean paced;
    private static boolean pending;
    private static boolean limited;
    private static long overruns;
    private static long softAnchors;
    /** How far behind the present the grid may be before it is pulled up to it. */
    static final long SOFT_NS = 500_000L;

    private Metronome() {
    }

    /** Called in place of vanilla's limiter. */
    public static void limit(int fps) {
        limited = true;
        try {
            long p = 1_000_000_000L / Math.max(1, fps);
            long now = System.nanoTime();
            if (p != period || next == 0) {
                period = p;
                next = now + p;
            } else {
                next += p;
                long late = now - next;
                if (late > 2_000_000L) {
                    // The frame took longer than its slot: it is not paced. Re-anchor instead of letting the grid
                    // drift behind and snap back later (that sawtooth is worse than no pacing at all).
                    if (late > p / 2) {
                        overruns++;
                    }
                    next = now;
                    pending = false;
                    lastDeadline = now;
                    return;
                }
                if (late > SOFT_NS) {
                    // A little late: still paced, but the grid never falls behind the present. A machine that runs
                    // just under the cap would otherwise drift up to the hard limit above and snap back, frame after
                    // frame (the sawtooth, in small).
                    next = now - SOFT_NS;
                    softAnchors++;
                }
            }
            long deadline = next;
            // Frame generation shows its frames inside this wait, on time.
            ee.vance.antimatter.fg.FrameGen.idle(deadline);
            sleep(deadline);
        } catch (Throwable t) {
            Guard.fail(Feature.METRONOME, t);
        }
    }

    /** The next frame begins at this moment and counts as paced ({@link ScreenClock}). */
    static void await(long deadline, long slot) {
        limited = true;
        period = slot;
        next = 0; // a limit that comes back begins its own grid
        sleep(deadline);
    }

    private static void sleep(long deadline) {
        while (true) {
            long rem = deadline - System.nanoTime();
            if (rem <= 2_000_000L) {
                break;
            }
            // Deliver input while waiting; wakes early on events, so loop.
            GLFW.glfwWaitEventsTimeout((rem - 1_500_000L) / 1e9);
            FrameTimeline.onPoll(System.nanoTime());
        }
        Waiter.until(deadline, null);
        GLFW.glfwPollEvents();
        FrameTimeline.onPoll(System.nanoTime());
        lastDeadline = deadline;
        pending = true;
    }

    /** Called at frame begin: the frame counts as paced only if the limiter woke it on the grid just now. */
    public static void beginFrame() {
        paced = pending;
        pending = false;
        limited = false;
    }

    /** A voluntary yield can put the render thread behind a burst of terrain jobs.
     * Respect the actual limiter even if another mod changed the effective frame rate. */
    static boolean keepYield(int cap, boolean vsync, boolean customPresentation) {
        return limited || FpsCap.limits(cap) || vsync || customPresentation;
    }

    public static boolean uncappedPlay(Minecraft mc) {
        return Feature.METRONOME.on() && mc != null && mc.level != null && mc.player != null
                && mc.screen == null && mc.getOverlay() == null && mc.isWindowActive() && !mc.isPaused()
                && !keepYield(mc.options.framerateLimit().get(), mc.options.enableVsync().get(),
                Feature.FRAMEGEN.on() || Feature.DRC_LATCH.on() || Feature.DRC_POINTS.on());
    }

    /** True between the limiter waking on its grid and the next frame begin: the frame cap is what limits us. */
    public static boolean wokeOnGrid() {
        return pending && Feature.METRONOME.on();
    }

    public static boolean pacedThisFrame() {
        return paced && Feature.METRONOME.on();
    }

    public static long lastDeadline() {
        return lastDeadline;
    }

    /** The limiter's slot length in ns (0 before the first limited frame). */
    public static long period() {
        return period;
    }

    public static long overruns() {
        return overruns;
    }

    /** Slightly late frames that pulled the grid up to the present instead of letting it drift. */
    public static long softAnchors() {
        return softAnchors;
    }
}
