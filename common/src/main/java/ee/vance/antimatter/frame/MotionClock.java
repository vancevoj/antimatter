package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.lane.Lane;
import net.minecraft.util.Util;

/**
 * Chooses the moment a frame shows: how far between two ticks everything stands, and where the mouse has turned the
 * camera. Motion looks even when that moment goes on by as much as the pictures on the screen are apart. The game takes
 * the whole millisecond in which a frame began. Here:
 * <ul>
 *   <li>Uncapped: the exact beginning of the frame. A frame that runs a game tick reaches the screen later than the
 *       others by what the tick costs, so it shows a moment that much later. When the graphics card is the limit, the wait for it
 *       swallows the tick and nothing is added: what counts is the measured time until the frame is handed over.</li>
 *   <li>Capped: the slot of the limiter that woke the frame ({@link Metronome}).</li>
 *   <li>VSync: the screen's own beat. Its length is measured, the frames follow it with a slow correction, and what
 *       is left of the scatter of the wake-ups stays out of the picture.</li>
 * </ul>
 * Never backwards and never past the next tick.
 */
public final class MotionClock {
    public static final int MODE_NOW = 0, MODE_PACED = 1, MODE_GRID = 2;
    private static long last;
    private static boolean fresh;
    private static int mode;
    private static long shifts, resyncs;
    /** How uneven the frames arrive: the mean distance from their mean, as a share of it. */
    private static double jitter = 1.0;
    /** The time between two pictures on a screen that sets the pace, as a slow mean. */
    private static double beat;
    private static long seenPresent;
    /** Nanoseconds from the beginning of a frame until it is handed to the screen, without and with a game tick. */
    private static double plain, ticking;
    private static boolean ticked;
    private static final ClockOffset GAME = new ClockOffset(Util::getNanos);

    private MotionClock() {
    }

    /** The same moment as the game's own clock counts it. */
    public static long gameTime(long nanos) {
        return nanos - GAME.get();
    }

    public static long sample(long now, boolean vsync) {
        spread();
        long t = now;
        mode = MODE_NOW;
        if (FrameTimeline.ready() && last != 0) {
            if (Metronome.pacedThisFrame()) {
                t = Metronome.lastDeadline();
                mode = MODE_PACED;
            } else if (vsync && jitter < 0.25 && beat > 0) {
                double steps = Math.max(1, Math.rint((now - last) / beat)), next = last + steps * beat, off = now - next;
                if (Math.abs(off) < 0.5 * beat) {
                    t = (long) (next + 0.1 * off);
                    mode = MODE_GRID;
                } else {
                    resyncs++;
                }
            }
        }
        fresh = true;
        return last = Math.max(last, t);
    }

    /** The frame runs a game tick: it is on the screen later than a frame without one, and shows that later moment. */
    public static long withTick(long t) {
        // With a drawing thread (lane/Lane) the tick runs beside the picture before and does not hold this one up.
        if (mode == MODE_GRID || plain == 0 || ticking == 0 || Lane.split()) return t;
        double later = Math.min(ticking - plain, 50e6);
        if (later <= 50_000) return t;
        shifts++;
        return last = t + (long) later;
    }

    public static void ticks(int ticks) {
        ticked = ticks > 0;
    }

    /** The frame is handed over. */
    static void onPresent(long now) {
        double took = now - FrameTimeline.begin();
        if (took <= 0 || took > 250e6) return;
        if (ticked) ticking = ticking == 0 ? took : ticking + 0.1 * (Math.min(took, 4 * ticking) - ticking);
        else plain = plain == 0 ? took : plain + 0.05 * (Math.min(took, 4 * plain) - plain);
        ticked = false;
    }

    private static void spread() {
        long p = FrameTimeline.lastPresent();
        if (p == seenPresent || !FrameTimeline.ready()) return;
        seenPresent = p;
        double mean = FrameTimeline.interval(), step = FrameTimeline.lastInterval();
        jitter += 0.1 * (Math.min(1.0, Math.abs(step - mean) / Math.max(1.0, mean)) - jitter);
        if (Math.abs(beat - mean) > 0.1 * mean) beat = mean;
        else if (Math.abs(step - beat) < 0.5 * beat) beat += 0.02 * (step - beat);
    }

    /** Whether the frame that is read now has its moment from here: from {@link #sample} until {@link #used}. */
    public static boolean fresh() {
        return fresh;
    }

    /** The last one who asks for this frame's moment has it. */
    public static void used() {
        fresh = false;
    }

    /** The moment of the current frame, as System.nanoTime counts. */
    public static long lastSample() {
        return last;
    }

    public static String modeName() {
        return switch (mode) {
            case MODE_PACED -> "limiter";
            case MODE_GRID -> "screen";
            default -> "exact clock";
        };
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "Motion timing: %s, by the %s; frames spread by %.1f%%, %d frames with a tick show a later moment, %d new starts; until handed over %.2f ms, with a tick %.2f ms",
                Feature.MSF_CLOCK.on() ? "on" : "off", modeName(), jitter * 100, shifts, resyncs, plain / 1e6, ticking / 1e6);
    }
}
