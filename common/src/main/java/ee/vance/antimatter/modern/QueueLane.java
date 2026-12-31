package ee.vance.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.backend.vulkan.VulkanQueue;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import org.lwjgl.sdl.SDLEvents;

import java.util.Locale;
import java.util.concurrent.locks.LockSupport;

/**
 * Handing a finished frame to the graphics card (submit), to the screen (present) and asking for the next image take
 * the driver a good part of a short frame, and nothing in them needs the thread that draws. Here one thread of its own
 * makes the three calls, in the game's order, while the next frame is already being made. The queue and the window's
 * images belong to one thread at a time: whoever needs them waits for the lane first (join), so there is never more than
 * one frame on it and none is added to the ones on their way.
 *
 * <p>Waiting belongs before the mouse and the keys are read. So with VSync the game keeps its own order, and when the lane
 * takes longer than a frame takes to draw, the next frame begins only so early that it need not wait at its end. The game
 * also keeps its order when handing over costs more than it saves, which is measured all the time.
 */
public final class QueueLane {
    /** What the window's surface does on the lane (mixin/vulkan/LaneSurfaceMixin). */
    public interface Surface {
        /** Present, then the next image if the window is still as it was. */
        void antimatter$showAndNext();
    }

    private static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");
    /** What has to be saved a frame, in nanoseconds. */
    private static final long SMALL = 15_000;
    private static final int TRIAL = 120;

    private static Thread worker;
    private static volatile Thread waiter;
    private static volatile int asked, done;
    private static volatile boolean asleep, awaited;
    private static volatile Throwable broken;

    // ---- the one piece of work, written before "asked" and read after it
    private static VulkanQueue.Submission submission;
    private static Surface surface;

    // ---- who may use it, and whether it pays (the thread that hands over)
    private static Surface shown, given;
    private static boolean free, software;
    private static boolean on;
    private static int frames, rest = TRIAL;
    private static double inPlace, moved, paid, drawing;
    private static long handedAt, begunAt, spentInPlace, paying;
    private static volatile long took;
    private static long taken, kept, waited, switches;

    private QueueLane() {
    }

    /** Whether this is the lane itself: the game's own code runs then. */
    public static boolean here() {
        return Thread.currentThread() == worker;
    }

    /** The surface was set up: only without VSync, where nobody wants to wait for the screen. {@code card}: what draws. */
    public static void mode(GpuSurface.PresentMode m, DeviceType card) {
        // Drawing by the processor: nothing to gain, and Mesa's software driver crashes when a frame is sent while another
        // thread asks for time marks (its vkGetQueryPoolResults touches the drawing state without the queue's lock).
        software = card == DeviceType.CPU;
        free = !software && (m == GpuSurface.PresentMode.IMMEDIATE || m == GpuSurface.PresentMode.MAILBOX);
        rest = TRIAL;
        on = false;
        frames = 0;
        inPlace = 0;
    }

    /** This frame's picture was copied to an image of the window: it is sent and shown next. */
    public static void picture(Surface s) {
        shown = s;
        if (begunAt != 0) drawing += 0.1 * (System.nanoTime() - begunAt - drawing);
        if (on && asleep) {
            awaited = true; // awake by the time the work comes
            LockSupport.unpark(worker);
        }
    }

    /** The frame is complete. True: the lane sends and shows it. */
    public static boolean take(VulkanQueue.Submission s) {
        join();
        Surface to = shown;
        shown = given = null;
        judge();
        if (!on || to == null) {
            kept++;
            return false;
        }
        long t = System.nanoTime();
        if (worker == null) start();
        submission = s;
        surface = given = to;
        asked++;
        if (asleep) LockSupport.unpark(worker);
        handedAt = System.nanoTime();
        paying += handedAt - t;
        taken++;
        return true;
    }

    /** Whether the frame that was just sent is being shown by the lane as well. */
    public static boolean took(Surface s) {
        boolean mine = given == s;
        given = null;
        return mine;
    }

    /** Time the same calls took on the thread that draws. */
    public static void inPlace(long ns) {
        spentInPlace += ns;
    }

    private static void judge() {
        if (!free || !Feature.QUEUE_LANE.on()) {
            on = false;
            return;
        }
        if (on) {
            moved += 0.05 * (took - moved);
            paid += 0.05 * (paying - paid);
            paying = 0;
            if (++frames < TRIAL) return;
            if (frames == 10_000) rest = TRIAL;
            if (moved - paid < SMALL) {
                on = false;
                switches++;
                rest = Math.min(rest * 4, 60_000);
                frames = 0;
                inPlace = 0;
            }
            return;
        }
        long now = spentInPlace;
        spentInPlace = 0;
        if (frames++ == 0) return;
        inPlace = inPlace == 0 ? now : inPlace + 0.05 * (now - inPlace);
        if (frames > rest && inPlace > SMALL) {
            on = true;
            frames = 0;
            moved = inPlace;
            paid = paying = 0;
            took = (long) inPlace;
        }
    }

    /** Whether the lane still works on the last frame. */
    public static boolean busy() {
        return done != asked;
    }

    /**
     * A frame begins. True: the lane still works on the last one, but will be through with it when this one is drawn. False:
     * it is through already, or takes unusually long and is waited for (join) before the input is read.
     */
    public static boolean begin() {
        long came = System.nanoTime(), now = came, soon = handedAt + (long) (moved - drawing), late = handedAt + Math.max(1_000_000, 4 * (long) moved);
        while (now < soon && busy()) {
            if (soon - now > 200_000) LockSupport.parkNanos(100_000);
            else Thread.onSpinWait();
            now = System.nanoTime();
        }
        paying += now - came;
        begunAt = now;
        return busy() && now < late;
    }

    /** Back when the lane has nothing left to do: the queue and the window's images are the caller's. Any thread. */
    public static void join() {
        if (done != asked && !here()) {
            long t = System.nanoTime();
            for (int i = 0; done != asked; i++) {
                if (i < 2_000) {
                    Thread.onSpinWait();
                    continue;
                }
                waiter = Thread.currentThread();
                if (done != asked) LockSupport.parkNanos(QueueLane.class, 1_000_000);
                waiter = null;
                // On Windows the driver may ask the window something while it shows a frame, and only the window's thread can answer.
                if (WINDOWS && System.nanoTime() - t > 2_000_000 && RenderSystem.isOnRenderThread()) SDLEvents.SDL_PumpEvents();
            }
            t = System.nanoTime() - t;
            paying += t;
            QueueTimes.add(QueueTimes.JOIN, t);
            waited++;
        }
        Throwable t = broken;
        if (t != null && !here()) {
            broken = null;
            throw QueueLane.<RuntimeException>same(t);
        }
    }

    /** What the driver said on the lane reaches the game as if it had made the call itself. */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T same(Throwable t) throws T {
        throw (T) t;
    }

    private static void start() {
        worker = new Thread(QueueLane::run, "Antimatter Queue Lane");
        worker.setDaemon(true);
        worker.setPriority(Thread.MAX_PRIORITY);
        worker.start();
        Log.info("Queue lane: frames are sent and shown by a thread of their own");
    }

    private static void run() {
        int mine = 0;
        while (true) {
            long until = 0;
            while (asked == mine) {
                if (awaited) {
                    if (until == 0) until = System.nanoTime() + 200_000;
                    else if (System.nanoTime() > until) awaited = false;
                    Thread.onSpinWait();
                    continue;
                }
                asleep = true;
                if (asked == mine && !awaited) LockSupport.park(QueueLane.class);
                asleep = false;
            }
            awaited = false;
            long t = System.nanoTime();
            try {
                submission.close();
                QueueTimes.end(QueueTimes.SUBMIT, t);
                surface.antimatter$showAndNext();
            } catch (Throwable e) {
                broken = e;
            }
            submission = null;
            surface = null;
            took = System.nanoTime() - t;
            done = ++mine;
            Thread w = waiter;
            if (w != null) LockSupport.unpark(w);
        }
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Queue lane: %s; %d frames sent by it, %d by the game's thread; the calls take %.0f us in place, %.0f on the lane, handing over and waiting for it %.0f; waited for it %d times, given up %d times",
                !Feature.QUEUE_LANE.on() ? "off" : software ? "not without a graphics card" : !free ? "not with VSync" : on ? "on" : "not worth it now", taken, kept, inPlace / 1e3, moved / 1e3, paid / 1e3, waited, switches);
    }
}
