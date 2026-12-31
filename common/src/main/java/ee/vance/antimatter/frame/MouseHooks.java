package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import org.lwjgl.glfw.GLFWCursorPosCallbackI;

/**
 * Glue between vanilla's MouseHandler and {@link MouseResampler}.
 *
 * <p>Arrival stamps: the GLFW cursor callback runs during event polling; vanilla only queues the event. We stamp it
 * right there (the real arrival, to within one poll), keep the stamp in a small FIFO keyed by position, and attach it
 * when vanilla's queued onMove runs.
 */
public final class MouseHooks {
    public static final MouseResampler RESAMPLER = new MouseResampler();

    private static final int FIFO = 256;
    private static final long[] STAMP = new long[FIFO];
    private static final double[] X = new double[FIFO];
    private static final double[] Y = new double[FIFO];
    private static int fifoHead;
    private static int fifoSize;

    private MouseHooks() {
    }

    public static void configure() {
        RESAMPLER.setMode(switch (Config.mouseMode) {
            case "always" -> MouseResampler.Mode.ALWAYS;
            case "off" -> MouseResampler.Mode.OFF;
            default -> MouseResampler.Mode.AUTO;
        });
    }

    public static GLFWCursorPosCallbackI wrap(GLFWCursorPosCallbackI original) {
        return (window, x, y) -> {
            if (Feature.MOUSE_RESAMPLE.on()) {
                push(System.nanoTime(), x, y);
            }
            original.invoke(window, x, y);
        };
    }

    private static void push(long t, double x, double y) {
        if (fifoSize == FIFO) {
            fifoHead = (fifoHead + 1) % FIFO;
            fifoSize--;
        }
        int i = (fifoHead + fifoSize) % FIFO;
        STAMP[i] = t;
        X[i] = x;
        Y[i] = y;
        fifoSize++;
    }

    /** Stamp for an onMove(x, y) that is about to run. Falls back to the last poll time. */
    public static long stampFor(double x, double y) {
        for (int k = 0; k < Math.min(fifoSize, 64); k++) {
            int i = (fifoHead + k) % FIFO;
            if (X[i] == x && Y[i] == y) {
                long t = STAMP[i];
                fifoHead = (i + 1) % FIFO;
                fifoSize -= k + 1;
                return t;
            }
        }
        return FrameTimeline.lastPoll();
    }

    public static void onMoved(long stamp, double dx, double dy) {
        if (dx == 0 && dy == 0) {
            return;
        }
        try {
            RESAMPLER.add(stamp, dx, dy, FrameTimeline.interval() > 0 ? FrameTimeline.interval() : 16_666_666.0);
        } catch (Throwable t) {
            Guard.fail(Feature.MOUSE_RESAMPLE, t);
        }
    }

    /**
     * Called at the head of handleAccumulatedMovement. Returns the resampled delta for the camera, or null to leave
     * vanilla's raw sum alone (screen open, mouse not grabbed, feature off).
     */
    public static double[] resampled(boolean cameraActive) {
        if (!Feature.MOUSE_RESAMPLE.on()) {
            RESAMPLER.clear();
            return null;
        }
        try {
            if (!cameraActive) {
                RESAMPLER.clear();
                return null;
            }
            long t = Feature.MSF_CLOCK.on() ? MotionClock.lastSample() : System.nanoTime();
            return RESAMPLER.take(t);
        } catch (Throwable th) {
            Guard.fail(Feature.MOUSE_RESAMPLE, th);
            return null;
        }
    }
}
