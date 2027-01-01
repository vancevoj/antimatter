package ee.vance.antimatter.frame;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import net.minecraft.client.Minecraft;

/** A completed post-swap poll permits at most one nearby pre-swap poll to be omitted.
 * The second poll still delivers input before the next frame. Render thread only. */
public final class FramePoll {
    private static final FramePoll LAST = new FramePoll();
    private static long skipped;
    private long window;
    private long finished;

    private static final class Hooks {
        static final boolean CLEAR = clear();
        private static boolean clear() {
            try {
                return ForeignPatches.unmodifiedByOthers(RenderSystem.class);
            } catch (Throwable unavailable) {
                return false;
            }
        }
    }

    void completed(long handle, long now) {
        window = handle;
        finished = now;
    }

    private long lastWindow;

    long lastHandle() {
        return lastWindow;
    }

    boolean recent(long handle, long now) {
        long previous = window;
        window = 0;
        lastWindow = previous;
        long age = now - finished;
        return previous != 0 && previous == handle && age >= 0 && age < 1_000_000;
    }

    /**
     * frame.pollWide: how long input that would have been read by the pre-swap poll may wait for the post-swap poll
     * instead, in microseconds (the replay, the swap and that poll). Vanilla reads such input at the pre-swap poll and
     * the next frame consumes it after the post-swap poll either way, so only the moment the callbacks run moves.
     */
    private static final long BOUND_NS = Math.max(0, 1000L) * 1000L;
    /** Start of the last pre-swap point and the duration from there to the end of the post-swap poll. */
    private static long swapStart;
    private static long lastSwapNs = Long.MAX_VALUE;
    private static long secondStart;
    private static long firstStart;
    // counters: polls run before and after the swap and their render thread time
    private static long firstPolls;
    private static long firstNs;
    private static long secondPolls;
    private static long secondNs;
    private static long wideSkips;

    public static void afterSwapPoll(long handle) {
        if (RenderSystem.isOnRenderThread()) {
            long now = System.nanoTime();
            LAST.completed(handle, now);
            if (secondStart != 0) {
                secondNs += now - secondStart;
                secondPolls++;
                secondStart = 0;
            }
            lastSwapNs = swapStart != 0 ? now - swapStart : Long.MAX_VALUE;
            swapStart = 0;
        }
    }

    /** Just before vanilla's post-swap poll (timing only). */
    public static void beforeSecondPoll() {
        if (RenderSystem.isOnRenderThread()) {
            secondStart = System.nanoTime();
        }
    }

    /** Just after vanilla's pre-swap poll when it ran (timing only). */
    public static void afterFirstPoll() {
        if (firstStart != 0) {
            firstNs += System.nanoTime() - firstStart;
            firstPolls++;
            firstStart = 0;
        }
    }

    public static boolean beforeSwapPoll(long handle, boolean emptyQueue) {
        if (!RenderSystem.isOnRenderThread()) return true;
        long now = System.nanoTime();
        swapStart = now;
        boolean recent = LAST.recent(handle, now);
        boolean wide = !recent && Feature.POLL_WIDE.on() && LAST.lastHandle() == handle && lastSwapNs < BOUND_NS;
        if (WindowReturn.fullFrame() || !(recent || wide) || !emptyQueue || Feature.PRESENT_DIRECT.on() || !Metronome.uncappedPlay(Minecraft.getInstance())
                || !Hooks.CLEAR) {
            firstStart = now;
            return true;
        }
        skipped++;
        if (wide) wideSkips++;
        return false;
    }

    public static long skipped() {
        return skipped;
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT,
                "Input polls: %d before the swap (%.1f us each), %d after it (%.1f us each), %d pre-swap polls skipped (%d by the swap bound of %d us)",
                firstPolls, firstPolls == 0 ? 0.0 : firstNs / 1e3 / firstPolls, secondPolls, secondPolls == 0 ? 0.0 : secondNs / 1e3 / secondPolls,
                skipped, wideSkips, BOUND_NS / 1000);
    }
}
