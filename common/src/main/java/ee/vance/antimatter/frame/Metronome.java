package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;

/**
 * The FPS limit on fixed slots. The game's own limiter counts each slot from the moment the last frame woke, so a frame
 * that comes a little late moves all that follow, and it runs hot for more than half a millisecond before every frame.
 * Here the slots stand still, a frame that is late by less than half a millisecond is followed by an earlier one, and the
 * thread sleeps until just before the slot, by as much as this computer's sleep was measured to be late ({@link Waiter}).
 */
public final class Metronome {
    /** How far the slots may lag behind before they are pulled up. */
    static final long SOFT_NS = 500_000L;
    private static long period, next, lastDeadline;
    private static boolean pending, paced;
    private static long waits, late;

    private Metronome() {
    }

    /** Instead of the game's limiter. False: it could not, the game's has to. */
    public static boolean limit(int fps) {
        try {
            long p = 1_000_000_000L / Math.max(1, fps), now = System.nanoTime();
            if (p != period || next == 0) {
                period = p;
                next = now + p;
            } else {
                next += p;
                long behind = now - next;
                if (behind > 2_000_000L) {
                    // Longer than its slot: the slots start again here, and this frame counts as uncapped.
                    late++;
                    next = now;
                    return true;
                }
                if (behind > SOFT_NS) next = now - SOFT_NS;
                else if (behind < -2 * p) next = now + p;
            }
            Waiter.until(next, null);
            lastDeadline = next;
            pending = true;
            waits++;
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.METRONOME, t);
            return false;
        }
    }

    static void beginFrame() {
        paced = pending;
        pending = false;
    }

    /** The limiter woke this frame on its slot. */
    public static boolean pacedThisFrame() {
        return paced && Feature.METRONOME.on();
    }

    public static long lastDeadline() {
        return lastDeadline;
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "Frame pacing: %s; %d frames on their slot, %d too long for it, this computer's sleep is %.2f ms late", Feature.METRONOME.on() ? "on" : "off", waits, late, Waiter.oversleepNs() / 1e6);
    }
}
