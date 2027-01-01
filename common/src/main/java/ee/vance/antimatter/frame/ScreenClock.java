package ee.vance.antimatter.frame;

import ee.vance.antimatter.early.FpsCap;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;

/**
 * VSync on: frames begin as evenly as the screen shows them ({@link SwapLock}). The swap is as it was, only the wait for
 * the screen moves out of it, to before the next frame begins. So the frame also sees input that came during the wait.
 */
public final class ScreenClock {
    private static final SwapLock LOCK = new SwapLock();
    private static final int NONE = FpsCap.UNLIMITED;
    private static long before, after, asked;
    private static int hz, said;
    private static boolean was;

    private ScreenClock() {
    }

    /** Right before and right after the game's glfwSwapBuffers. */
    public static void beforeSwap() {
        before = System.nanoTime();
        after = 0;
    }

    public static void afterSwap() {
        after = System.nanoTime();
    }

    /** The frame limit for the end of this frame. 260 (none) when the screen itself sets the pace, and then the wait is over already. */
    public static int limit(Minecraft mc, int fps) {
        long from = before, to = after;
        before = after = 0;
        if (!Feature.METRONOME.on()) return fps;
        try {
            if (from == 0 || to == 0 || !mc.options.enableVsync().get() || mc.level == null || !mc.isWindowActive()
                    || Feature.FRAMEGEN.on() || Feature.DRC_LATCH.on() || Feature.DRC_POINTS.on()) {
                return leave(fps);
            }
            if (to - asked > 1_000_000_000L) {
                asked = to;
                var monitor = mc.getWindow().findBestMonitor();
                hz = monitor == null ? 0 : monitor.getCurrentMode().getRefreshRate();
            }
            if (hz < 30 || fps < hz) return leave(fps); // the player's own lower limit
            long begin = LOCK.next(from, to, hz);
            if (LOCK.locked() != was) {
                was = !was;
                if (said++ < 6) Log.info(was ? String.format(java.util.Locale.ROOT, "VSync: frames begin with the screen, %.2f Hz", 1e9 / LOCK.period()) : "VSync: frames begin as soon as the swap is through");
            }
            if (begin != 0) Metronome.await(begin, LOCK.period());
            return LOCK.off() ? fps : NONE;
        } catch (Throwable t) {
            Guard.fail(Feature.METRONOME, t);
            return fps;
        }
    }

    private static int leave(int fps) {
        LOCK.reset();
        was = false;
        return fps;
    }
}
