package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.machine.Machine;
import ee.vance.antimatter.probe.Forensics;
import ee.vance.antimatter.probe.Probe;
import ee.vance.antimatter.probe.StallWatch;
import ee.vance.antimatter.probe.Watch;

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
            ee.vance.antimatter.probe.GpuReset.load();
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
                    || ee.vance.antimatter.api.ShaderBridge.gpuTiming() || FrameTimeline.worker != null
                    || ee.vance.antimatter.scale.RenderScale.adaptiveTimingDue(FrameTimeline.frameIndex())
                    || ("performance".equals(ee.vance.antimatter.core.Config.hudFps) && Feature.HUD.on()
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
            ee.vance.antimatter.hud.FpsOverlay.onFrame(now);
            Governor.onPresent(now);
            FrameFence.afterSwap();
            FrameSync.afterSwap();
            ee.vance.antimatter.present.ShotRead.frame();
            Probe.onPresent(now);
            Forensics.frameEnd(now);
        } catch (Throwable t) {
            Guard.fail(Feature.PROBE, t);
        }
    }
}
