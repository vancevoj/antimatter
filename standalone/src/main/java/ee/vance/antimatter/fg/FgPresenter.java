package ee.vance.antimatter.fg;

import ee.vance.antimatter.core.Log;
import org.lwjgl.opengl.GL;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

/**
 * Frame generation's present thread: it owns the window and its swaps, the game's render thread never swaps.
 *
 * <p>Why: on one GL context a generated frame can only be shown when the render thread is free (present points,
 * frame start, the limiter's wait). Uncapped and GPU-bound, it never is: the next real frame always comes first. With
 * a thread of its own, generated frames are shown between real ones at the display's own interval, whatever the
 * render thread is doing.
 *
 * <p>Hand-off, with the render thread waiting only where it costs nothing:
 * <ul>
 *   <li>The render thread renders a real frame as always, copies its finished image (and, from the split, its world
 *       layer, depth and entity motion) into a free slot, puts a fence behind it and hands the slot over in a
 *       one-place mailbox. A slot still in the mailbox when the next one comes is taken back if the graphics card is
 *       done with it: the present thread is busy and gets the newer one. If the card is not done, it is more than a
 *       frame behind. Then the render thread waits until the older frame is taken ({@link #hold}): to replace it
 *       would mean that no frame is ever finished in time, and the picture stood still. The card has the next frame
 *       in its queue already, so it never waits.</li>
 *   <li>The present thread takes the slot once its fence signaled (checked with a timeout, never blocking the game),
 *       shows it, and generates frames from it and the one before until the next real frame arrives. A slot it no
 *       longer needs goes back with a fence behind its last read; the render thread's GPU (not its CPU) waits on it
 *       before writing the slot again.</li>
 *   <li>Four slots: two shown from, one in the mailbox, one being rendered.</li>
 * </ul>
 * Cadence: generated frames are spaced max(refresh period, real interval / n) after the real one; with VSync each
 * present waits for its vblank (glFinish after the swap), without VSync they are timed by the clock. Extrapolation
 * shows real frames at once and fills the gaps; interpolation shows n - 1 in-between frames first and the real frame
 * last (one real interval of added latency, the price of interpolation everywhere).
 *
 * <p>GLX only for now (X11 and XWayland, which is how Minecraft runs on Linux by default); elsewhere frame
 * generation keeps its single-thread path. Every GL and GLX call is in {@link FgGl}.
 */
public final class FgPresenter {
    /** The present thread owns the window: the render thread does not swap. */
    static volatile boolean running;
    private static Thread thread;
    /** Why the present thread cannot run in this session (null: it can, or it was not tried yet). */
    static String unavailable;
    static String state = "not started";
    private static boolean tested;

    private record Pub(int slot, long fence, long at, byte mode, double recv) {
    }

    private record Rel(int slot, long fence) {
    }

    private static final AtomicReference<Pub> MAILBOX = new AtomicReference<>();
    private static final ConcurrentLinkedQueue<Rel> FREE = new ConcurrentLinkedQueue<>();

    // Render thread to present thread.
    private static volatile float pubYaw;
    private static volatile float pubPitch;
    private static volatile long pubAt;
    static volatile boolean vsync;
    static volatile long refreshNs;
    static volatile int mult = 2;
    static volatile boolean interp;
    /** Set by the present thread when it failed; the render thread then stops it and falls back. */
    static volatile String fault;
    static volatile long heartbeat;
    /** When a frame was last on the screen, and how many were handed over since. */
    private static volatile long shownAt;
    private static volatile int unseen;

    // Present thread only.
    private static int cur = -1;
    private static int prev = -1;
    private static long lastPresent;
    private static long lastAdopt;
    private static double realIv;
    private static long seqStart;
    private static int seqK;
    private static int seqN;
    private static double spacing;
    private static double costEma;
    private static long curShownAt;
    private static int lastInterval = -1;

    // Stats: a ring of present times and kinds (0 real, 3 generated), written by the present thread.
    static final int RING = 8192;
    static final long[] TIMES = new long[RING];
    static final byte[] KINDS = new byte[RING];
    static final float[] YAWS = new float[RING];
    static final float[] PITCHES = new float[RING];
    static final byte[] MODES = new byte[RING];
    static final double[] RECVS = new double[RING];
    private static volatile long logFrom;
    private static byte curMode;
    private static double curRecv;
    static volatile long head;
    static volatile long genPresents;
    static volatile long genNs;
    // Render thread.
    static long published;
    static long taken;
    static long noSlot;
    /** How often the render thread waited for a card that is behind. */
    static long held;
    static String lastStop = "";
    /** The last reason that went to the game log: each is said once in a row. */
    private static String told = "";

    private FgPresenter() {
    }

    // ------------------------------------------------------------------ render thread

    /** Starts the present thread on the game's window. False (with the reason kept) when it cannot run here. */
    static boolean start(long window, int exclude) {
        if (running) {
            return true;
        }
        if (unavailable != null) {
            return false;
        }
        String why;
        try {
            why = FgGl.Glx.open(window);
        } catch (Throwable t) {
            why = "GLX: " + t;
        }
        if (why != null) {
            refuse(why);
            return false;
        }
        MAILBOX.set(null);
        FREE.clear();
        for (int i = 0; i < FgGl.SLOTS; i++) {
            if (i != exclude) {
                FREE.add(new Rel(i, 0));
            }
        }
        fault = null;
        int testSlot = -1;
        long testFence = 0;
        if (!tested) {
            testSlot = exclude == 0 ? 1 : 0;
            FgGl.clearFinal(testSlot, 0.2f, 0.6f, 0.4f);
            testFence = FgGl.fence();
        }
        if (!FgGl.Glx.renderToHidden()) {
            FgGl.deleteFence(testFence);
            refuse("could not move the game's context off its window");
            FgGl.Glx.renderToWindow();
            return false;
        }
        CountDownLatch ready = new CountDownLatch(1);
        String[] result = new String[1];
        int ts = testSlot;
        long tf = testFence;
        int w = FgGl.width;
        int h = FgGl.height;
        running = true;
        heartbeat = shownAt = System.nanoTime();
        unseen = 0;
        thread = new Thread(() -> run(ts, tf, w, h, ready, result), "Antimatter frame generation present");
        thread.setDaemon(true);
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
        boolean ok;
        try {
            ok = ready.await(2, TimeUnit.SECONDS) && result[0] == null;
        } catch (InterruptedException e) {
            ok = false;
        }
        FgGl.deleteFence(testFence);
        if (!ok) {
            String r = result[0] == null ? "the present thread did not start" : result[0];
            stop(0, r);
            refuse(r);
            return false;
        }
        if (!tested) {
            tested = true;
            Log.info("Frame generation: present thread self-test passed (shared context on the game's window, GLX)");
        }
        state = "running";
        return true;
    }

    private static void refuse(String why) {
        unavailable = why;
        state = "off: " + why;
        Log.info("Frame generation: no present thread here, frames are shown from the render thread instead: " + why);
    }

    /**
     * Stops the present thread and gives the window back to the render thread. With {@code mainFbo} set, this frame
     * (rendered for the present thread) is copied to the window so that the swap that follows shows it.
     */
    static void stop(int mainFbo, String why) {
        if (thread == null) {
            running = false;
            return;
        }
        running = false;
        LockSupport.unpark(thread);
        try {
            thread.join(1000);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        if (thread.isAlive()) {
            unavailable = "the present thread did not stop in time";
        }
        thread = null;
        FgGl.Glx.renderToWindow();
        if (mainFbo != 0) {
            FgGl.blitToWindow(mainFbo);
        }
        Pub p = MAILBOX.getAndSet(null);
        if (p != null) {
            FgGl.deleteFence(p.fence);
        }
        FgGl.deleteFence(ahead);
        ahead = 0;
        for (Rel r; (r = FREE.poll()) != null; ) {
            FgGl.deleteFence(r.fence);
        }
        lastStop = why;
        state = unavailable != null ? "off: " + unavailable : "stopped: " + why;
        if (!why.equals(told)) {
            told = why;
            Log.info("Frame generation: " + state + " (real frames handed over " + published + ", replaced before shown " + taken + ", shown " + head + ")");
        }
    }

    /** A slot to render the next real frame into (its last reader finished on the GPU first), or -1. */
    static int acquire() {
        Rel r = FREE.poll();
        if (r == null) {
            // The present thread holds two and the mailbox one: take the unshown one back (a newer frame is coming).
            Pub p = ahead != 0 && FgGl.signaled(ahead, 0) ? MAILBOX.getAndSet(null) : null;
            if (p != null) {
                FgGl.deleteFence(p.fence);
                taken++;
                return p.slot;
            }
            // The present thread is between taking a slot and returning its oldest: a few instructions.
            long end = System.nanoTime() + 2_000_000L;
            while ((r = FREE.poll()) == null && System.nanoTime() < end) {
                Thread.onSpinWait();
            }
            if (r == null) {
                noSlot++;
                return -1;
            }
        }
        if (r.fence != 0) {
            FgGl.gpuWait(r.fence);
            FgGl.deleteFence(r.fence);
        }
        return r.slot;
    }

    /** The slot's real frame is complete in the render thread's command stream: hand it over. */
    static void publish(int slot) {
        // One fence for each side: whoever has made or taken one deletes it.
        long f = FgGl.fence();
        long mine = FgGl.fence();
        byte mode = (byte) (-1);
        Pub old = MAILBOX.get();
        if (old != null && !FgGl.signaled(ahead, 0) && !hold(old)) {
            // The older one is done first, so that one stays.
            FgGl.deleteFence(f);
            FgGl.deleteFence(mine);
            FREE.add(new Rel(slot, 0));
            taken++;
            published++;
            unseen++;
            return;
        }
        FgGl.deleteFence(ahead);
        ahead = mine;
        old = MAILBOX.getAndSet(new Pub(slot, f, System.nanoTime(), mode, ee.vance.antimatter.drc.Drc.arrived()));
        if (old != null) {
            FgGl.deleteFence(old.fence);
            FREE.add(new Rel(old.slot, 0));
            taken++;
        }
        published++;
        unseen++;
        Thread t = thread;
        if (t != null) {
            LockSupport.unpark(t);
        }
    }

    /** The render thread's own fence behind the frame in the mailbox, 0: there was none yet. */
    private static long ahead;
    /** No frame takes longer than this: a card that slow, or a driver that lost the fence. */
    private static final long PATIENCE = 250_000_000L;
    /** So long the present thread has to take a frame that is done. If it does not, it is busy (it waits for the screen). */
    private static final long MOMENT = 1_000_000L;

    /** Waits until the frame in the mailbox is taken. Input goes on meanwhile. False: it is still not done. */
    private static boolean hold(Pub old) {
        long now = System.nanoTime(), end = now + PATIENCE, done = 0;
        held++;
        while (running && fault == null && MAILBOX.get() == old && now < end) {
            FrameGen.lookInput(now);
            if (done == 0) {
                if (FgGl.signaled(ahead, 500_000L)) {
                    done = System.nanoTime();
                }
            } else if (now - done > MOMENT) {
                return true;
            } else {
                LockSupport.parkNanos(50_000L);
            }
            now = System.nanoTime();
        }
        return done != 0 || MAILBOX.get() != old;
    }

    /** Whether real frames come and none of them reaches the screen. */
    static boolean starved(long now) {
        return unseen > 30 && now - shownAt > 1_000_000_000L;
    }

    /** The player's predicted yaw and pitch (newest mouse motion applied), for extrapolated frames. */
    static void angles(float yaw, float pitch, long at) {
        pubYaw = yaw;
        pubPitch = pitch;
        pubAt = at;
    }

    /** Shown frames so far (real and generated). */
    public static long presents() {
        return head;
    }

    public static boolean running() {
        return running;
    }

    // ------------------------------------------------------------------ present thread

    private static void run(int testSlot, long testFence, int w, int h, CountDownLatch ready, String[] result) {
        boolean bound = false;
        try {
            if (!FgGl.Glx.presentToWindow()) {
                result[0] = "could not make the present context current on the game's window";
                return;
            }
            bound = true;
            GL.createCapabilities();
            FgGl.presentThread = Thread.currentThread();
            if (FgGl.PRESENT.vao == 0) {
                FgGl.initCtx(FgGl.PRESENT);
            }
            lastInterval = -1;
            interval();
            if (testSlot >= 0) {
                if (!FgGl.signaled(testFence, 500_000_000L)) {
                    result[0] = "self-test: the render thread's fence never signaled in the present context";
                    return;
                }
                FgGl.showFinal(testSlot, 0);
                int px = FgGl.backPixel(w / 2, h / 2);
                int r = px & 0xff;
                int g = (px >> 8) & 0xff;
                int b = (px >> 16) & 0xff;
                if (Math.abs(r - 51) > 3 || Math.abs(g - 153) > 3 || Math.abs(b - 102) > 3) {
                    result[0] = String.format(Locale.ROOT, "self-test: the present context saw %d,%d,%d instead of 51,153,102", r, g, b);
                    return;
                }
            }
            cur = prev = -1;
            lastPresent = lastAdopt = 0;
            realIv = 0;
            seqN = seqK = 0;
            costEma = 1_000_000.0;
            ready.countDown();
            loop();
        } catch (Throwable t) {
            if (ready.getCount() > 0) {
                result[0] = "present thread: " + t;
            } else {
                fault = t.toString();
                Log.info("Frame generation: present thread failed, back to the render thread: " + t);
            }
        } finally {
            if (bound) {
                try {
                    FgGl.Glx.presentRelease();
                } catch (Throwable ignored) {
                    // the render thread rebinds its own context either way
                }
            }
            FgGl.presentThread = null;
            GL.setCapabilities(null);
            ready.countDown();
        }
    }

    private static void interval() {
        int want = vsync ? 1 : 0;
        if (want != lastInterval) {
            FgGl.Glx.interval(want);
            lastInterval = want;
        }
    }

    private static void loop() {
        while (running) {
            long now = System.nanoTime();
            heartbeat = now;
            interval();
            long due = due();
            Pub p = MAILBOX.get();
            if (p != null) {
                long wait = Math.max(0L, Math.min(due - now, 2_000_000L));
                if (FgGl.signaled(p.fence, wait)) {
                    if (MAILBOX.compareAndSet(p, null)) {
                        adopt(p);
                    }
                    continue;
                }
            } else if (due > now) {
                LockSupport.parkNanos(Math.min(due - now, 2_000_000L));
                continue;
            }
            if (System.nanoTime() >= due) {
                step();
            }
        }
    }

    /** A new real frame: the newest two are shown from, the one before goes back to the render thread. */
    private static void adopt(Pub p) {
        long now = System.nanoTime();
        FgGl.deleteFence(p.fence);
        if (lastAdopt != 0) {
            long iv = now - lastAdopt;
            realIv = realIv == 0 || iv > 250_000_000L ? iv : realIv + 0.15 * (iv - realIv);
        }
        lastAdopt = now;
        if (prev >= 0) {
            FREE.add(new Rel(prev, FgGl.fence()));
        }
        FrameGen.Slot s = FrameGen.slot(p.slot);
        // A frame without a world layer (a screen, a non-layerable frame) breaks the pair.
        if (cur >= 0 && s.valid && FrameGen.slot(cur).valid) {
            prev = cur;
        } else {
            if (cur >= 0) {
                FREE.add(new Rel(cur, FgGl.fence()));
            }
            prev = -1;
        }
        cur = p.slot;
        curMode = p.mode;
        curRecv = p.recv;
        int n = mult;
        long refresh = refreshNs;
        boolean gen = n > 1 && s.valid && realIv > 0;
        spacing = Math.max(refresh, realIv / n);
        seqN = gen ? n : 1;
        seqK = 0;
        if (interp && gen && prev >= 0) {
            // In-between frames first, the real frame last.
            seqStart = 0;
            step();
        } else {
            seqN = gen ? n : 1;
            showReal();
            seqStart = lastPresent;
            seqK = 1;
        }
    }

    /** When the next step of the current sequence is due (Long.MAX_VALUE: nothing until the next real frame). */
    private static long due() {
        if (cur < 0 || seqK >= seqN || seqStart == 0) {
            return Long.MAX_VALUE;
        }
        double lead = vsync ? Math.min(refreshNs, spacing) : costEma;
        long display = seqStart + (long) (seqK * spacing);
        if (!interp && realIv > 0 && display > lastAdopt + realIv - 0.5 * spacing) {
            // Extrapolation: the next real frame is about to come; it is better than a guess.
            return Long.MAX_VALUE;
        }
        return display - (long) lead;
    }

    private static void step() {
        boolean interpolating = interp && prev >= 0 && seqN > 1;
        if (interpolating) {
            if (seqK >= seqN - 1) {
                showReal();
                seqK = seqN;
                return;
            }
            int k = seqK + 1;
            FrameGen.Slot a = FrameGen.slot(prev);
            FrameGen.Slot b = FrameGen.slot(cur);
            long content = FgMath.contentInterpolated(a.cam.time, b.cam.time, k, seqN);
            FgMath.Cam c = FgMath.at(a.cam, b.cam, content, new FgMath.Cam());
            float wb = (float) k / seqN;
            showGenerated(true, prev, cur, 1f - wb, wb, c, content);
            if (seqStart == 0) {
                seqStart = lastPresent;
            }
            seqK++;
            return;
        }
        long display = vsync ? seqStart + (long) (seqK * spacing) : System.nanoTime() + (long) costEma;
        FrameGen.Slot b = FrameGen.slot(cur);
        // The content runs on from the real frame by the time since it was shown (a real frame shows its own sample
        // instant, a little in the past: generated frames keep that offset, so motion stays even).
        long content = FgMath.contentExtrapolated(b.cam.time, curShownAt, display);
        FgMath.Cam c = new FgMath.Cam();
        if (prev >= 0) {
            FgMath.at(FrameGen.slot(prev).cam, b.cam, content, c);
        } else {
            c.set(b.cam);
            c.time = content;
        }
        if (pubAt > b.cam.time) {
            // The camera turns with the newest mouse motion (the display-rate camera's look model).
            c.yaw = b.cam.yaw + (pubYaw - b.playerYaw);
            c.pitch = Math.max(-90f, Math.min(90f, b.cam.pitch + (pubPitch - b.playerPitch)));
        }
        showGenerated(false, prev, cur, 0f, 1f, c, content);
        seqK++;
    }

    private static void showReal() {
        FgGl.showFinal(cur, 0);
        FrameGen.Slot s = FrameGen.slot(cur);
        swap((byte) (interp && prev >= 0 && seqN > 1 ? 4 : 0), s.cam.yaw, s.cam.pitch);
        curShownAt = lastPresent;
    }

    private static void showGenerated(boolean interpolate, int a, int b, float wa, float wb, FgMath.Cam c, long content) {
        long t0 = System.nanoTime();
        FrameGen.generate(interpolate, a, b, wa, wb, c, content, FrameGen.useCompute(), 0);
        swap((byte) 3, c.yaw, c.pitch);
        long cost = System.nanoTime() - t0;
        if (!vsync) {
            costEma += 0.1 * (cost - costEma);
        }
        genNs += cost;
        genPresents++;
    }

    private static void swap(byte kind, float yaw, float pitch) {
        FgGl.Glx.swap();
        if (vsync) {
            FgGl.finish(); // returns at the vblank: the next frame is timed from it
        }
        long now = System.nanoTime();
        lastPresent = shownAt = now;
        unseen = 0;
        long hd = head;
        int i = (int) (hd % RING);
        TIMES[i] = now;
        KINDS[i] = kind;
        YAWS[i] = yaw;
        PITCHES[i] = pitch;
        MODES[i] = curMode;
        RECVS[i] = curRecv;
        head = hd + 1;
    }

    // ------------------------------------------------------------------ stats

    /** Presents in the last {@code windowNs}: shown per second, generated per second, interval p50, p99, spread. */
    static double[] recent(long windowNs) {
        long hd = head;
        long now = System.nanoTime();
        List<Long> iv = new ArrayList<>();
        int gen = 0;
        int count = 0;
        long newest = 0;
        for (long k = hd - 1; k >= Math.max(0, hd - RING + 1) && k > 0; k--) {
            long t = TIMES[(int) (k % RING)];
            if (now - t > windowNs) {
                break;
            }
            long t0 = TIMES[(int) ((k - 1) % RING)];
            iv.add(t - t0);
            count++;
            if (KINDS[(int) (k % RING)] == 3) {
                gen++;
            }
            newest = Math.max(newest, t);
        }
        if (iv.isEmpty()) {
            return new double[]{0, 0, 0, 0, 0};
        }
        long[] a = iv.stream().mapToLong(Long::longValue).toArray();
        Arrays.sort(a);
        double mean = Arrays.stream(a).average().orElse(0);
        double var = 0;
        for (long x : a) {
            var += (x - mean) * (x - mean);
        }
        double cv = mean > 0 ? Math.sqrt(var / a.length) / mean : 0;
        double secs = windowNs / 1e9;
        return new double[]{count / secs, gen / secs, a[a.length / 2] / 1e6, a[Math.min(a.length - 1, (int) (a.length * 0.99))] / 1e6, cv};
    }

    static List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add("Present thread: " + state + (lastStop.isEmpty() ? "" : " (last stop: " + lastStop + ")"));
        if (running || head > 0) {
            double[] r = recent(2_000_000_000L);
            out.add(String.format(Locale.ROOT, "  last 2 s: %.1f shown per second (%.1f generated), interval median %.2f ms, p99 %.2f ms, spread %.2f",
                    r[0], r[1], r[2], r[3], r[4]));
            out.add(String.format(Locale.ROOT, "  real frames handed over %d, replaced before shown %d, waited for the card %d, no free slot %d; generated %.2f ms each (CPU)",
                    published, taken, held, noSlot, genPresents == 0 ? 0 : genNs / 1e6 / genPresents));
        }
        return out;
    }

    /** The presents log restarts here (stats reset). */
    public static void markLog() {
        logFrom = head;
    }

    /** Debug: presents since the stats reset, in the display-rate camera's presents log columns (t_ns,yaw,pitch,kind,mode,recv). */
    public static List<String> csv() {
        long hd = head;
        List<String> out = new ArrayList<>();
        for (long k = Math.max(logFrom, hd - RING + 1); k < hd; k++) {
            int i = (int) (k % RING);
            out.add(TIMES[i] + "," + YAWS[i] + "," + PITCHES[i] + "," + KINDS[i] + "," + MODES[i] + "," + RECVS[i]);
        }
        return out;
    }
}
