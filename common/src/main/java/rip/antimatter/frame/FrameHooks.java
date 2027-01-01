package rip.antimatter.frame;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.machine.Machine;
import rip.antimatter.probe.Forensics;
import rip.antimatter.probe.Probe;
import rip.antimatter.probe.StallWatch;
import rip.antimatter.probe.Watch;

/**
 * Called from the three frame marks in Minecraft.runTick. Render thread only. Pacing runs every frame; the GPU timer,
 * the frame probe and stall forensics only while someone looks ({@link Watch}) or a feature needs GPU times.
 */
public final class FrameHooks {
    /** This frame issues GPU timer queries (decided at begin, kept for submit so a query is never left open). */
    private static boolean timing;
    /** The benchmark asks how long the graphics card works. */
    public static volatile boolean wanted;

    private FrameHooks() {
    }

    public static void begin() {
        try {
            Machine.initGl();
            rip.antimatter.probe.GpuReset.load();
            StallWatch.frameBegin(net.minecraft.client.Minecraft.getInstance());
        } catch (Throwable t) {
            Guard.fail(Feature.FORENSICS, t);
        }
        try {
            FrameFence.beforeFrame();
            Metronome.beginFrame();
            long now = System.nanoTime();
            FrameTimeline.onBegin(now);
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            Watch.frame(now, mc.getDebugOverlay().showDebugScreen());
            Governor.vsync = mc.options.enableVsync().get();
            Governor.beginFrame(now);
            timing = wanted || Watch.on() || Feature.ANTI_LAG.on() || Feature.DRC_LATCH.on() || Feature.DRC_POINTS.on() || Feature.FRAMEGEN.on()
                    || rip.antimatter.api.ShaderBridge.gpuTiming() || FrameTimeline.worker != null
                    || rip.antimatter.scale.RenderScale.adaptiveTimingDue(FrameTimeline.frameIndex())
                    || ("performance".equals(rip.antimatter.core.Config.hudFps) && Feature.HUD.on()
                            && mc.level != null && !mc.options.hideGui && mc.screen == null);
            if (timing) {
                GpuTimer.onBegin();
            }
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
            if (timing) {
                GpuTimer.onSubmit();
            }
            PresentLock.beforeSwap(now, net.minecraft.client.Minecraft.getInstance().options.enableVsync().get());
        } catch (Throwable t) {
            Guard.fail(Feature.PROBE, t);
        }
    }

    public static void present() {
        StallWatch.frameEnd(); // first: nothing below may keep the stall watch from seeing the frame end
        try {
            long now = System.nanoTime();
            FrameTimeline.onPresent(now);
            rip.antimatter.hud.FpsOverlay.onFrame(now);
            Governor.onPresent(now);
            FrameFence.afterSwap();
            FrameSync.afterSwap();
            rip.antimatter.present.ShotRead.frame();
            Probe.onPresent(now);
            Forensics.frameEnd(now);
        } catch (Throwable t) {
            Guard.fail(Feature.PROBE, t);
        }
    }
}
