package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.GpuFence;

/**
 * One GPU fence per frame, armed and checked only right after the swap ({@code frame.sync}).
 *
 * <p>Ring buffers that the GPU reads (terrain command slots, staged upload ranges, render core segments) used to arm
 * and poll their own fences in the middle of the frame. Mesa's Intel driver (iris) runs its back end on a driver
 * thread, and there every fence creation (iris gives the threaded layer no asynchronous fence) and every check of a
 * fence not yet seen signaled first waits until the driver thread has worked through everything queued so far: each
 * mid-frame fence stalled the render thread and turned driver thread work into render thread time. Right after the
 * swap the queue is empty, because the swap itself drains it: a fence armed there covers exactly the frame just
 * presented, and its check costs one quick kernel query.
 *
 * <p>Users take a {@link #token()} (the number of the frame now being recorded) where they used to arm a fence, and ask
 * {@link #done(long)} where they used to poll it. A token is done once the fence armed after that frame's swap has
 * signaled. That fence follows every command of the frame, including everything recorded before the old mid-frame
 * fence, so nothing is reused earlier than before; at most a frame later. No GL call happens at a token or a check.
 *
 * <p>Fallback: when the frame hook stops running (the probe feature off, no swaps for a second) or the driver fails a
 * fence, the GPU is drained once with a full finish, every token issued so far counts as done, and the users go back
 * to their own fences until frames run again. Render thread only.
 */
public final class FrameSync {
    private static final int RING = 16;
    private static final GpuFence[] FENCES = new GpuFence[RING];
    /** Frame number each ring slot's fence covers (0: slot free). */
    private static final long[] COVERS = new long[RING];
    /** Next slot to arm, and oldest armed slot. */
    private static int armHead;
    private static int pollHead;
    private static int pending;
    /** The frame being recorded now (tokens), and the newest frame whose GPU work is known to be finished. */
    private static long frame = 1;
    private static long completed;
    /** Everything issued before this token is done regardless of fences (after a drain). */
    private static long drainedBelow;
    private static long lastSwapNs;
    private static boolean running;
    private static boolean broken;
    /** GPU access (swapped out by the unit test). */
    static java.util.function.Supplier<GpuFence> create = () -> Gpu.device().createFence();
    static java.util.function.Consumer<GpuFence> signal = f -> Gpu.device().encoder().signal(f);
    static Runnable finish = org.lwjgl.opengl.GL11C::glFinish;
    static java.util.function.BooleanSupplier enabled = Feature.FRAME_SYNC::on;
    static java.util.function.LongSupplier clock = System::nanoTime;
    static java.util.function.Consumer<Throwable> onFail = t -> Guard.fail(Feature.FRAME_SYNC, t);

    // counters (read by /antimatter)
    static long armed;
    static long polls;
    static long signaled;
    static long ringFull;
    static long drains;
    static long tokens;
    static long waits;

    private FrameSync() {
    }

    /** True while tokens may be taken: the feature is on and the swap hook ran within the last second. */
    public static boolean usable() {
        if (!running) {
            return false;
        }
        if (broken || !enabled.getAsBoolean() || clock.getAsLong() - lastSwapNs > 1_000_000_000L) {
            stop();
            return false;
        }
        return true;
    }

    /** The frame now being recorded. Work recorded now is finished once {@link #done(long)} says so. */
    public static long token() {
        tokens++;
        return frame;
    }

    /** True once all GPU work of frame {@code token} and of every frame before it has finished. Never calls GL. */
    public static boolean done(long token) {
        return token <= completed || token < drainedBelow;
    }

    /**
     * Rare path (a ring of the caller ran out): wait up to {@code timeoutNs} for the token's frame. The current frame
     * has no fence yet, so a token of the current frame drains the GPU, as a fence armed now and waited on would.
     */
    public static boolean await(long token, long timeoutNs) {
        if (done(token)) {
            return true;
        }
        waits++;
        try {
            if (token >= frame) {
                drain();
                return true;
            }
            for (int k = 0; k < pending; k++) {
                int s = (pollHead + k) % RING;
                if (COVERS[s] >= token) {
                    if (FENCES[s].await(timeoutNs)) {
                        check(k);
                    }
                    return done(token);
                }
            }
        } catch (Throwable t) {
            fail(t);
            return true;
        }
        return done(token);
    }

    /** Minecraft.runTick right after the swap and the post-swap event poll (the driver queue is empty here). */
    public static void afterSwap() {
        if (!enabled.getAsBoolean() || broken) {
            if (running) {
                stop();
            }
            return;
        }
        try {
            lastSwapNs = clock.getAsLong();
            running = true;
            collect();
            if (pending < RING) {
                int s = armHead;
                GpuFence f = FENCES[s];
                if (f == null) {
                    f = FENCES[s] = create.get();
                }
                signal.accept(f);
                COVERS[s] = frame;
                armHead = (s + 1) % RING;
                pending++;
                armed++;
            } else {
                ringFull++; // the next fence that arms covers this frame too (fences signal in order)
            }
            frame++;
        } catch (Throwable t) {
            fail(t);
        }
    }

    /**
     * At most two checks a frame, never of the fence of the frame just presented (the GPU is still on it). Fences signal
     * in order, so the newest older fence that has signaled completes every frame before it without checks of its own:
     * check the second newest fence; if it is still busy (the GPU is more than a frame behind), check the oldest. Where
     * a check is expensive (measured, as on drivers that synchronize their own thread for it), only every other frame
     * checks; the users' rings hold enough frames for that.
     */
    private static void collect() {
        if (pending < 2) {
            return;
        }
        if (slowChecks && (frame & 1) != 0) {
            return;
        }
        if (!check(pending - 2) && pending > 2) {
            check(0);
        }
    }

    /** Checks the pending fence {@code k} places after the oldest; when signaled, completes it and every older one. */
    private static boolean check(int k) {
        int s = (pollHead + k) % RING;
        GpuFence f = FENCES[s];
        long t0 = clock.getAsLong();
        polls++;
        boolean ok = f.pollSubmitted();
        long ns = clock.getAsLong() - t0;
        checkNs += 0.02 * (Math.min(ns, 1_000_000) - checkNs);
        slowChecks = checkNs > SLOW_CHECK_NS;
        if (f.failed()) {
            throw new IllegalStateException("frame fence failed");
        }
        if (!ok) {
            return false;
        }
        completed = Math.max(completed, COVERS[s]);
        for (int j = 0; j <= k; j++) {
            int r = pollHead;
            FENCES[r].reset();
            COVERS[r] = 0;
            pollHead = (r + 1) % RING;
            pending--;
        }
        signaled++;
        return true;
    }

    /** Average check time above which only every other frame checks. */
    private static final double SLOW_CHECK_NS = 8_000.0;
    private static double checkNs;
    private static boolean slowChecks;

    private static void fail(Throwable t) {
        broken = true;
        onFail.accept(t);
        stop();
    }

    /** Finish the GPU once, count every token issued so far as done, release the fences. */
    private static void stop() {
        running = false;
        drain();
        for (int i = 0; i < RING; i++) {
            if (FENCES[i] != null) {
                try {
                    FENCES[i].reset();
                } catch (Throwable ignored) {
                    // the drain already finished everything
                }
            }
            COVERS[i] = 0;
        }
        pending = 0;
        pollHead = armHead = 0;
    }

    private static void drain() {
        drains++;
        try {
            finish.run();
        } catch (Throwable ignored) {
            // no context: nothing can be in flight either
        }
        drainedBelow = frame + 1;
        completed = Math.max(completed, frame);
        frame++;
    }

    public static String stats() {
        return "Frame sync: " + (running ? "on" : broken ? "failed" : "idle") + ", " + armed + " fences armed after the swap, "
                + polls + " checks (" + signaled + " signaled), " + tokens + " tokens, " + waits + " waits, " + ringFull
                + " frames without a free fence, " + drains + " drains, " + (frame - 1 - completed) + " frames in flight, "
                + String.format(java.util.Locale.ROOT, "%.1f us a check%s", checkNs / 1e3, slowChecks ? " (every other frame)" : "");
    }

    static void resetForTest() {
        for (int i = 0; i < RING; i++) {
            FENCES[i] = null;
            COVERS[i] = 0;
        }
        armHead = pollHead = pending = 0;
        frame = 1;
        completed = drainedBelow = 0;
        running = broken = slowChecks = false;
        checkNs = 0;
        armed = polls = signaled = ringFull = drains = tokens = waits = 0;
    }
}
