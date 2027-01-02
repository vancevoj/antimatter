package rip.antimatter.frame;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.hud.FpsOverlay;
import rip.antimatter.machine.Machine;
import rip.antimatter.probe.Forensics;
import rip.antimatter.probe.GpuReset;
import rip.antimatter.probe.Probe;
import rip.antimatter.probe.StallWatch;
import rip.antimatter.probe.Watch;
import rip.antimatter.scale.RenderScale;
import net.minecraft.client.Minecraft;

/** The three marks of a frame: it begins, its work is sent to the GPU, it is handed to the screen. Render thread only. */
public final class FrameHooks {
    private static boolean timing;
    /** The benchmark asks how long the graphics card works. */
    public static volatile boolean wanted;

    private FrameHooks() {
    }

    public static void begin() {
        Metronome.beginFrame();
        begin(System.nanoTime());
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
            timing = wanted || FrameTimeline.worker != null || Watch.on() || RenderScale.adaptiveTimingDue(FrameTimeline.frameIndex()) || "performance".equals(Config.hudFps) && Feature.HUD.on() && mc.level != null && !mc.options.hideGui && mc.screen == null;
            if (timing) GpuTimer.onBegin();
            Forensics.frameBegin(now);
        } catch (Throwable t) {
            Guard.fail(Feature.PROBE, t);
        }
    }

    public static void submit() {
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
        long now = System.nanoTime();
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
