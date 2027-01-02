package rip.antimatter.loop;

import java.util.concurrent.locks.LockSupport;

/** Waits for the next frame of a frame limit: sleeps as long as that is safe and only watches the clock for the last bit. */
public final class Pacer {
    private static long next;
    /** How much longer than asked this computer sleeps, in ns; follows what is measured. */
    private static long late = 200000;

    private Pacer() {
    }

    private static boolean locked;
    public static void beforeSwap(net.minecraft.client.Minecraft mc) {
        locked = rip.antimatter.core.Feature.PRESENT_LOCK.on() && mc.isFramerateLimitBelowMax()
                && !mc.gameSettings.enableVsync;
        if (locked) sync(mc.getLimitFramerate());
    }

    public static boolean locked() { return locked; }

    public static void sync(int fps) {
        if (fps <= 0) return;
        long step = 1000000000L / fps, now = System.nanoTime();
        if (next == 0 || now - next > step * 2 || next - now > step * 2) next = now; // a new limit, or far behind: no catching up
        else {
            for (long left; (left = next - now) > late + 50000; now = System.nanoTime()) {
                long ask = left - late;
                LockSupport.parkNanos(ask);
                long over = System.nanoTime() - now - ask;
                late = over > late ? Math.min(over, 4000000) : late - (late - Math.max(over, 50000) >> 6);
            }
            while (System.nanoTime() < next) Thread.yield();
        }
        next += step;
    }
}
