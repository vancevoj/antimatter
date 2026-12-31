package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.hud.FpsOverlay;
import ee.vance.antimatter.lane.Lane;
import ee.vance.antimatter.machine.Machine;
import ee.vance.antimatter.probe.Forensics;
import ee.vance.antimatter.probe.GpuReset;
import ee.vance.antimatter.probe.Probe;
import ee.vance.antimatter.probe.StallWatch;
import ee.vance.antimatter.probe.Watch;
import ee.vance.antimatter.scale.RenderScale;
import net.minecraft.client.Minecraft;

/** The three marks of a frame: it begins, its work is sent to the GPU, it is handed to the screen. Render thread only. */
public final class FrameHooks {
    private static boolean timing;
    /** The benchmark asks how long the graphics card works. */
    public static volatile boolean wanted;
    /** The next frame began while the one before was still drawn: its marks wait for the other's. */
    private static long ahead;

    private FrameHooks() {
    }

    public static void begin() {
        Metronome.beginFrame();
        if (Lane.split()) ahead = System.nanoTime();
        else begin(System.nanoTime());
    }

    private static void begin(long now) {
        Minecraft mc = Minecraft.getInstance();
        try {
            Machine.probe();
            GpuReset.load(); // what hung this graphics card before stays off for a while
            StallWatch.frameBegin(mc);
        } catch (Throwable t) {
            Guard.fail(Feature.FORENSICS, t);
        }
        try {
            FrameTimeline.onBegin(now);
            Governor.vsync = mc.options.enableVsync().get();
            Governor.beginFrame(now);
            Watch.frame(now, mc.debugEntries.isOverlayVisible());
            timing = wanted || FrameTimeline.worker != null || Watch.on() || RenderScale.adaptiveTimingDue(FrameTimeline.frameIndex()) || "performance".equals(Config.hudFps) && Feature.HUD.on() && mc.level != null && !mc.gui.hud.isHidden() && mc.gui.screen() == null;
            if (timing && !Lane.split()) GpuTimer.onBegin();
            Forensics.frameBegin(now);
        } catch (Throwable t) {
            Guard.fail(Feature.PROBE, t);
        }
    }

    /** The drawing thread finished a picture (told on the game thread, before the next one is handed over). */
    public static void drawn(long submitted, long presented) {
        FrameTimeline.onSubmit(submitted);
        Governor.onSubmit(submitted);
        present(presented);
        long a = ahead;
        ahead = 0;
        if (a != 0) begin(a);
    }

    public static boolean timing() {
        return timing;
    }

    public static void gpuBegin() {
        GpuTimer.onBegin();
    }

    public static void gpuEnd() {
        GpuTimer.onSubmit();
    }

    public static void submit() {
        if (Lane.parted()) return; // the drawing thread's mark counts
        try {
            long now = System.nanoTime();
            FrameTimeline.onSubmit(now);
            Governor.onSubmit(now);
            if (timing) GpuTimer.onSubmit();
        } catch (Throwable t) {
            Guard.fail(Feature.PROBE, t);
        }
    }

    public static void present() {
        if (Lane.parted()) return;
        long now = System.nanoTime();
        Lane.presented();
        MotionClock.onPresent(now);
        present(now);
    }

    private static void present(long now) {
        StallWatch.frameEnd(); // first: nothing below may keep the stall watch from seeing the frame end
        try {
            FrameTimeline.onPresent(now);
            Governor.onPresent(now);
            Probe.onPresent(now);
            Forensics.frameEnd(now);
            FpsOverlay.onFrame(now);
        } catch (Throwable t) {
            Guard.fail(Feature.PROBE, t);
        }
    }
}
