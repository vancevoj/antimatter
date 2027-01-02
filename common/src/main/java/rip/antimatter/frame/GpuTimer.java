package rip.antimatter.frame;

import rip.antimatter.core.Log;
import org.lwjgl.opengl.ARBTimerQuery;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GLContext;

/** Timestamp pairs do not claim the game's elapsed-time query. Only read a pair when both ends are ready. */
public final class GpuTimer {
    private static final int RING = 6;
    private static final int[] names = new int[RING * 2];
    private static final long[] frames = new long[RING];
    private static boolean checked, available;
    private static long count, last, sample;
    private static double mean;
    private static int slot = -1;

    private GpuTimer() {}

    public static boolean supported() { return available; }
    public static long collected() { return count; }
    public static long lastSampleFrame() { return sample; }
    public static double gpuTime() { return mean; }
    public static long lastGpuTime() { return last; }

    private static void initialize() {
        checked = true;
        ContextCapabilities caps = GLContext.getCapabilities();
        if (!caps.OpenGL15 || !(caps.OpenGL33 || caps.GL_ARB_timer_query)) return;
        for (int i = 0; i < names.length; i++) names[i] = GL15.glGenQueries();
        available = true;
    }

    static void begin(long frame) {
        slot = -1;
        try {
            if (!checked) initialize();
            if (!available) return;
            int i = (int) (frame % RING);
            if (rip.antimatter.core.Feature.SYNC_TRIM.on() && frames[i] != 0 && (frame & 1) == 0
                    && frame - frames[i] < 2 * RING) return;
            int begin = names[2 * i], end = names[2 * i + 1];
            if (frames[i] != 0) {
                if (GL15.glGetQueryObjecti(end, GL15.GL_QUERY_RESULT_AVAILABLE) == 0
                        || GL15.glGetQueryObjecti(begin, GL15.GL_QUERY_RESULT_AVAILABLE) == 0) return;
                long a = ARBTimerQuery.glGetQueryObjectui64(begin, GL15.GL_QUERY_RESULT);
                long b = ARBTimerQuery.glGetQueryObjectui64(end, GL15.GL_QUERY_RESULT);
                if (frames[i] > sample && frame - frames[i] <= 2 * RING && b > a && b - a < 1_000_000_000L) {
                    sample = frames[i];
                    last = b - a;
                    mean = count++ == 0 ? last : mean + .125 * (last - mean);
                }
                frames[i] = 0;
            }
            ARBTimerQuery.glQueryCounter(begin, ARBTimerQuery.GL_TIMESTAMP);
            slot = i;
        } catch (RuntimeException | LinkageError failed) {
            disable(failed);
        }
    }

    static void end(long frame) {
        if (slot < 0) return;
        try {
            ARBTimerQuery.glQueryCounter(names[2 * slot + 1], ARBTimerQuery.GL_TIMESTAMP);
            frames[slot] = frame;
            slot = -1;
        } catch (RuntimeException | LinkageError failed) {
            disable(failed);
        }
    }

    private static void disable(Throwable failed) {
        available = false;
        slot = -1;
        Log.warn("Using processor time for frame work: " + failed);
    }

    public static void close() {
        for (int i = 0; i < names.length; i++) if (names[i] != 0) {
            GL15.glDeleteQueries(names[i]);
            names[i] = 0;
        }
        checked = available = false;
    }
}
