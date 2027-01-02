package rip.antimatter.frame;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLEvents;
import org.lwjgl.sdl.SDLTimer;
import org.lwjgl.sdl.SDL_Event;

import java.util.Locale;

/**
 * The mouse between the game's window library and the camera.
 * <ul>
 *   <li>Every report carries the time it was made (SDL notes it down); {@link MouseResampler} spreads it over the time until the next
 *       one, and each frame takes what belongs to the moment it shows.</li>
 *   <li>With VSync the game reads the mouse first and then waits for the screen to take the next frame, often for most of
 *       a refresh. The reports that came in during that wait are taken as well, before the camera is set.</li>
 * </ul>
 */
public final class MouseHooks {
    public static final MouseResampler RESAMPLER = new MouseResampler();
    private static final int ROOM = 256;
    private static final long[] STAMP = new long[ROOM];
    private static final double[] X = new double[ROOM], Y = new double[ROOM];
    private static int head, size;
    private static final ClockOffset CLOCK = new ClockOffset(SDLTimer::SDL_GetTicksNS);
    private static boolean late;
    private static SDL_Event.Buffer events;
    private static long waits, reports;
    private static double waited;

    static {
        RESAMPLER.setMode(switch (Config.mouseMode) {
            case "always" -> MouseResampler.Mode.ALWAYS;
            case "off" -> MouseResampler.Mode.OFF;
            default -> MouseResampler.Mode.AUTO;
        });
    }

    private MouseHooks() {
    }

    /** A report comes out of the window library's queue. */
    public static void arrived(long stamp, double x, double y) {
        if (!Feature.MOUSE_RESAMPLE.on()) return;
        long offset = CLOCK.get(), now = System.nanoTime();
        if (size == ROOM) {
            head = (head + 1) % ROOM;
            size--;
        }
        int i = (head + size++) % ROOM;
        STAMP[i] = made(stamp, offset, now);
        X[i] = x;
        Y[i] = y;
    }

    /** Some window systems give no time, or one that stands still: a report that seems older than a few frames was made now. */
    static long made(long stamp, long offset, long now) {
        long t = stamp + offset;
        return stamp == 0 || t > now || now - t > 250_000_000L ? now : t;
    }

    /** The time of the report the game works on now. */
    public static long stampFor(double x, double y) {
        for (int k = 0; k < Math.min(size, 64); k++) {
            int i = (head + k) % ROOM;
            if (X[i] != x || Y[i] != y) continue;
            head = (i + 1) % ROOM;
            size -= k + 1;
            return STAMP[i];
        }
        return System.nanoTime();
    }

    public static void onMoved(long stamp, double dx, double dy) {
        if (dx == 0 && dy == 0 || !Feature.MOUSE_RESAMPLE.on()) return;
        try {
            RESAMPLER.add(stamp, dx, dy, FrameTimeline.interval() > 0 ? FrameTimeline.interval() : 16_666_666.0);
        } catch (Throwable t) {
            Guard.fail(Feature.MOUSE_RESAMPLE, t);
        }
    }

    /** What the camera turns by in this frame, or null: as the game has it. */
    public static double[] resampled(boolean camera) {
        if (!Feature.MOUSE_RESAMPLE.on() || !camera) {
            RESAMPLER.clear();
            return null;
        }
        try {
            return RESAMPLER.take(!late && Feature.MSF_CLOCK.on() && MotionClock.fresh() ? MotionClock.lastSample() : System.nanoTime());
        } catch (Throwable t) {
            Guard.fail(Feature.MOUSE_RESAMPLE, t);
            return null;
        }
    }

    /** The wait for the screen is over after {@code ns}: what the mouse did meanwhile turns the camera of this frame. */
    public static void afterWait(Minecraft mc, long ns) {
        if (ns < 300_000L || !Feature.MOUSE_LATE.on() || mc.player == null || mc.gui.screen() != null || !mc.mouseHandler.isMouseGrabbed()) return;
        try {
            if (events == null) events = SDL_Event.malloc(64);
            SDLEvents.SDL_PumpEvents();
            int got, all = 0;
            do {
                got = SDLEvents.SDL_PeepEvents(events, SDLEvents.SDL_GETEVENT, SDLEvents.SDL_EVENT_MOUSE_MOTION, SDLEvents.SDL_EVENT_MOUSE_MOTION);
                for (int i = 0; i < got; i++) mc.sdlEventHandler.handleMouseMotionEvent(events.get(i));
                all += Math.max(0, got);
            } while (got == events.capacity());
            waits++;
            waited += ns;
            reports += all;
            if (all == 0 && RESAMPLER.pending() == 0) return;
            late = true;
            mc.mouseHandler.handleAccumulatedMovement();
        } catch (Throwable t) {
            Guard.fail(Feature.MOUSE_LATE, t);
        } finally {
            late = false;
        }
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Mouse: a report every %.2f ms, %s, its clock known to %.1f us; %d waits for the screen of %.2f ms, %d reports taken after them", RESAMPLER.reportIntervalNs() / 1e6,
                Feature.MOUSE_RESAMPLE.on() ? RESAMPLER.spreading() ? "spread" : "as they come" : "not touched", CLOCK.width() / 2e3, waits, waits == 0 ? 0 : waited / waits / 1e6, reports);
    }
}
