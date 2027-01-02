package rip.antimatter.frame;

import com.mojang.blaze3d.systems.TimerQuery;

/** GPU time of whole frames, through the game's own timer query. It measures only while somebody looks or Auto asks. */
public final class GpuTimer {
    private static TimerQuery.FrameProfile frame;
    private static boolean running;
    /** Written by the thread that draws, read by the game's. */
    private static volatile double average;
    private static volatile long last, sampleFrame = -1;
    private static long begunAt = -1;

    private GpuTimer() {
    }

    public static boolean supported() {
        return true;
    }

    static void onBegin() {
        TimerQuery q = TimerQuery.getInstance();
        if (frame != null && frame.isDone()) {
            long time = frame.get();
            frame = null;
            if (time > 0) {
                last = time;
                sampleFrame = begunAt;
                average = average == 0 ? time : average + 0.1 * (time - average);
            }
        }
        // The game measures with the same query while it shows its charts.
        if (frame != null || running || q.isRecording()) return;
        q.beginProfile();
        running = true;
        begunAt = FrameTimeline.frameIndex();
    }

    static void onSubmit() {
        if (!running) return;
        running = false;
        frame = TimerQuery.getInstance().endProfile();
    }

    /** Nanoseconds the GPU worked on the last measured frame. */
    public static double lastGpuTime() {
        return last;
    }

    /** The number of that frame (-1: none yet). */
    public static long lastSampleFrame() {
        return sampleFrame;
    }

    /** The same, as a slow average. */
    public static double gpuTime() {
        return average;
    }
}
