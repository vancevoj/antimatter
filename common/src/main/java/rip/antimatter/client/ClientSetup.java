package rip.antimatter.client;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import rip.antimatter.boot.BootReport;
import rip.antimatter.core.Feature;
import rip.antimatter.frame.FrameFence;
import rip.antimatter.frame.FrameTimeline;
import rip.antimatter.frame.GpuTimer;
import rip.antimatter.frame.Metronome;
import rip.antimatter.frame.MotionClock;
import rip.antimatter.frame.MouseHooks;
import rip.antimatter.frame.PresentLock;
import rip.antimatter.frame.Waiter;
import rip.antimatter.gui.GuiSetup;
import rip.antimatter.gui.GuiStats;
import rip.antimatter.gui.IconAtlas;
import rip.antimatter.chunks.UploadBudget;
import rip.antimatter.frame.Governor;
import rip.antimatter.machine.Machine;
import rip.antimatter.machine.ThreadHygiene;
import rip.antimatter.present.DirectPresent;
import rip.antimatter.probe.Forensics;
import rip.antimatter.probe.Probe;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class ClientSetup {
    private ClientSetup() {
    }

    private static int capeTicks;

    public static void init(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ScreenEvent.Init.Post.class,
                rip.antimatter.capes.CapeScreen::attach);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class,
                event -> rip.antimatter.bench.Bench.tick());
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre.class,
                event -> rip.antimatter.bench.Bench.beforeFrame());
        // First start in this instance: the recommended video settings for this device, once.
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> DeviceSettings.tick());
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> RivalsNotice.tick());
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> rip.antimatter.land.Land.tick());
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> rip.antimatter.core.Live.tick());
        rip.antimatter.core.Live.after = f -> {
            Minecraft mc = Minecraft.getInstance();
            // chunks are built with or without the sides between leaves
            if (f == rip.antimatter.core.Feature.LEAF_CULL && mc.level != null) mc.levelRenderer.allChanged();
            if (f == rip.antimatter.core.Feature.TAB_STAR) rip.antimatter.capes.TabStars.switched();
        };
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> rip.antimatter.capes.TabStars.tick());
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> rip.antimatter.discord.Discord.tick());
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent.class, e -> e.register(ZoomKey.make()));
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, e -> {
            if (rip.antimatter.core.Config.showCapes && ++capeTicks >= 200) {
                capeTicks = 0;
                rip.antimatter.capes.PlayerCapes.prune();
            }
        });
        modBus.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, FMLClientSetupEvent.class,
                e -> rip.antimatter.boot.ModOrderProbe.check("client setup start"));
        modBus.addListener(FMLClientSetupEvent.class, e -> e.enqueueWork(ClientSetup::indexMods));
        modBus.addListener(net.neoforged.bus.api.EventPriority.LOWEST, FMLClientSetupEvent.class,
                e -> rip.antimatter.boot.ModOrderProbe.check("client setup end"));
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent.class, e -> e.registerAboveAll(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("antimatter", "fps"), rip.antimatter.hud.FpsOverlay::render));
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, e -> register(e.getDispatcher()));
        // Keep the hardware choice independent of optional frame probes.
        modBus.addListener(FMLClientSetupEvent.class, e -> e.enqueueWork(Machine::initGl));
        // Hooks MixinExtras applies after the mixin plugin's postApply are verified here, before each frame uses them.
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre.class, e -> rip.antimatter.core.HookAudit.drain());
        NeoForge.EVENT_BUS.addListener(CustomizeGuiOverlayEvent.DebugText.class, ClientSetup::debugText);
        NeoForge.EVENT_BUS.addListener(ViewportEvent.ComputeCameraAngles.class, e -> {
            if (rip.antimatter.probe.Watch.on()) {
                var pos = e.getCamera().getPosition();
                Probe.onCamera(e.getYaw(), pos.x, pos.y, pos.z);
            }
        });
        GuiSetup.init(modBus);
        rip.antimatter.gui.Prewarm.init();
        ThreadHygiene.start();
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn.class,
                e -> ThreadHygiene.playing(true));
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut.class,
                e -> {
                    ThreadHygiene.playing(false);
                    rip.antimatter.capes.PlayerCapes.clear();
                });
        if (rip.antimatter.core.Feature.DISTANT_WORKERS.on()) {
            modBus.addListener(net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent.class,
                    event -> event.enqueueWork(rip.antimatter.machine.DistantWorkers::apply));
        } else if (rip.antimatter.core.Feature.DISTANT_PACING.on()) {
            modBus.addListener(net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent.class,
                    event -> event.enqueueWork(rip.antimatter.machine.DistantPacing::install));
        }
        rip.antimatter.boot.BootClient.init();
        rip.antimatter.memory.MemoryClient.init();
        rip.antimatter.maps.MapAtlas.init(modBus);
    }

    public static void registerConfigScreen(net.neoforged.fml.ModContainer container) {
        rip.antimatter.platform.Seam.configScreen(container);
    }

    /** Package to mod map for stall forensics. */
    private static void indexMods() {
        rip.antimatter.platform.Seam.modPackages(Forensics::registerMod);
    }

    public static void registerAtlas(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("antimatter")
                .then(Commands.literal("gui").executes(c -> say(c, GuiStats.lines()))
                        .then(Commands.literal("on").executes(c -> {
                            IconAtlas.enabled = true;
                            return say(c, List.of("GUI icon atlas on"));
                        }))
                        .then(Commands.literal("off").executes(c -> {
                            IconAtlas.enabled = false;
                            return say(c, List.of("GUI icon atlas off (vanilla icons) until on or restart"));
                        }))
                        .then(Commands.literal("reset").executes(c -> {
                            IconAtlas.reset(true);
                            GuiStats.reset();
                            return say(c, List.of("GUI icon atlas cleared"));
                        }))));
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("antimatter")
                .executes(c -> say(c, stats()))
                .then(Commands.literal("machine").executes(c -> say(c, Machine.lines())))
                .then(Commands.literal("boot").executes(c -> say(c, BootReport.lines(false)))
                        .then(Commands.literal("reloads").executes(c -> say(c, BootReport.lines(true)))))
                .then(Commands.literal("stalls").executes(c -> say(c, Forensics.report(10))))
                .then(Commands.literal("features").executes(c -> say(c, features())))
                .then(Commands.literal("memory").executes(c -> say(c, rip.antimatter.memory.Memory.lines())))
                .then(Commands.literal("light").executes(c -> say(c, rip.antimatter.light.LightStats.lines()))
                        .then(Commands.literal("reset").executes(c -> {
                            rip.antimatter.light.LightStats.reset();
                            return say(c, List.of("Light counters reset"));
                        })))
                .then(Commands.literal("batch").executes(c -> say(c, List.of(String.format(java.util.Locale.ROOT,
                        "Draw batching: %s; %.1f draw calls per frame (last 300 frames)",
                        rip.antimatter.batch.Batcher.statsLine(), rip.antimatter.batch.DrawStats.avgDraws())))))
                .then(Commands.literal("fx").executes(c -> say(c, rip.antimatter.fx.FxStats.lines())))
                .then(Commands.literal("events").executes(c -> say(c, rip.antimatter.events.FastBus.lines())))
                .then(Commands.literal("render").executes(c -> say(c, List.of(rip.antimatter.land.Land.stats(), rip.antimatter.model.FastModel.stats(), rip.antimatter.cull.EntityCull.stats(),
                        rip.antimatter.animtex.AnimTex.stats(), rip.antimatter.ambient.AmbientBiomes.stats(), rip.antimatter.quad.QuadFast.stats(), rip.antimatter.particle.ParticleFast.stats(), rip.antimatter.maps.MapAtlas.stats(), rip.antimatter.hud.SpriteBatch.stats(), rip.antimatter.frame.SectionLists.stats()))))
                .then(Commands.literal("core").executes(c -> say(c, List.of(rip.antimatter.rendercore.Submit.stats(),
                        rip.antimatter.rendercore.FastShader.stats()))))
                .then(Commands.literal("oled").executes(c -> say(c, rip.antimatter.oled.Oled.lines())))
                .then(Commands.literal("drc").executes(c -> say(c, rip.antimatter.drc.Drc.lines())))
                .then(Commands.literal("scale").executes(c -> say(c, scaleLines())))
                .then(Commands.literal("framegen").executes(c -> say(c, rip.antimatter.fg.FrameGen.lines())))
                .then(Commands.literal("blur").executes(c -> say(c, List.of(rip.antimatter.blur.BlurCache.line()))))
                .then(Commands.literal("terrain").executes(c -> say(c, rip.antimatter.terrain.Terrain.lines()))
                        .then(Commands.literal("reset").executes(c -> {
                            rip.antimatter.terrain.Terrain.resetStats();
                            return say(c, List.of("Terrain stats cleared"));
                        })))
                .then(Commands.literal("mesher").executes(c -> say(c, List.of(rip.antimatter.mesher.Mesher.stats(), rip.antimatter.terrain.QuietChange.line(), rip.antimatter.worldgen.AquiferFast.line()))))
                .then(Commands.literal("reset").executes(c -> {
                    Probe.reset();
                    Forensics.clear();
                    rip.antimatter.drc.Drc.resetStats();
                    rip.antimatter.fg.FrameGen.resetStats();
                    return say(c, List.of("Stats cleared"));
                }))
                .then(Commands.literal("dump").executes(c -> {
                    try {
                        Path p = Probe.dump(FMLPaths.GAMEDIR.get().resolve("antimatter-frames.csv"));
                        return say(c, List.of("Wrote " + p));
                    } catch (Exception ex) {
                        return say(c, List.of("Dump failed: " + ex));
                    }
                })));
    }

    /** /antimatter scale: the render scale, then the shadow quality of shader packs. */
    private static List<String> scaleLines() {
        List<String> out = new java.util.ArrayList<>(rip.antimatter.scale.RenderScale.lines());
        out.addAll(rip.antimatter.scale.ShadowQuality.lines());
        return out;
    }

    private static int say(CommandContext<CommandSourceStack> c, List<String> lines) {
        // Any /antimatter command counts as looking: the probes collect for the next 5 minutes.
        rip.antimatter.probe.Watch.look();
        for (String l : lines) {
            c.getSource().sendSystemMessage(Component.literal(l));
        }
        return 1;
    }

    public static List<String> stats() {
        Probe.Stats s = Probe.stats(Probe.N - 1);
        List<String> out = new ArrayList<>();
        if (s.frames() < 10) {
            out.add("Antimatter measures only while you look: collecting frame numbers now, ask again in a few seconds.");
        }
        out.add(String.format("Antimatter, last %d frames: %.0f FPS, 1%% low %.0f, 0.1%% low %.0f", s.frames(), s.fps(), s.low1(), s.low01()));
        out.add(s.smooth().line());
        out.add(String.format("Motion judder vs display: vanilla timing %.1f%%, Antimatter %.1f%% (%s)",
                s.judderVanilla() * 100, s.judderOurs() * 100, MotionClock.modeName()));
        out.add(String.format("Tick frames cost %.2f ms vs %.2f ms plain; %d tick frames sampled for their real display time",
                FrameTimeline.tickCost() / 1e6, FrameTimeline.plainCost() / 1e6, MotionClock.tickShifts()));
        out.add(String.format("CPU %.2f ms, GPU %.2f ms%s, present jitter %.1f%%, render thread allocates %.0f KB per frame", s.cpuMs(),
                s.gpuMs(), GpuTimer.supported() ? "" : " (no timers)", MotionClock.presentJitter() * 100, s.allocKbPerFrame()));
        out.add(String.format("Anti-lag: %s, delay %.2f ms, margin %.2f ms, GPU idle gap %.2f ms",
                FrameFence.gpuBound() ? "GPU-bound" : "not GPU-bound", FrameFence.antiLagDelayMs(), FrameFence.antiLagMarginMs(),
                GpuTimer.idleGap() / 1e6));
        out.add(String.format("Latency, frame start to GPU done: %.1f ms average, %.1f ms p99 (scanout comes on top)", s.latencyMs(), s.latencyP99Ms()));
        out.add(String.format("Mouse: report every %.2f ms, %s", MouseHooks.RESAMPLER.reportIntervalNs() / 1e6,
                MouseHooks.RESAMPLER.spreading() ? "resampled" : "pass-through"));
        out.add(String.format("Pacing: fence waits %d (avg %.2f ms), limiter overruns %d, grid pulled up %d, OS oversleep %.0f us, present lock %.2f ms on %d capped frames (%d waits, avg %.2f ms), %d pre-swap polls skipped",
                FrameFence.waits(), FrameFence.avgWaitMs(), Metronome.overruns(), Metronome.softAnchors(), Waiter.oversleepNs() / 1e3,
                PresentLock.lockMs(), PresentLock.engaged(), PresentLock.waits(), PresentLock.avgWaitMs(),
                rip.antimatter.frame.FramePoll.skipped()));
        out.add(rip.antimatter.frame.FramePoll.stats());
        out.add(rip.antimatter.frame.FrameSync.stats());
        out.add(String.format(java.util.Locale.ROOT, "Sky colour: %d blurs, %d from the colour table (%d table fills)",
                rip.antimatter.fx.SkyColor.blurs, rip.antimatter.fx.SkyColor.tableBlurs, rip.antimatter.fx.SkyColor.tableFills));
        out.add(String.format(java.util.Locale.ROOT, "Vertex data: %d dynamic uploads kept the bytes their buffer already held, %d sent",
                rip.antimatter.rendercore.SameBytes.kept, rip.antimatter.rendercore.SameBytes.sent));
        out.add(Governor.line());
        out.add(DirectPresent.line());
        out.add(UploadBudget.line());
        out.add(rip.antimatter.chunks.BuildOrder.line());
        out.add(ThreadHygiene.line());
        out.add(rip.antimatter.gui.InstantKeys.stats());
        out.add(rip.antimatter.gui.Prewarm.stats());
        out.add(rip.antimatter.boot.cache.Prefetch.worldReport());
        return out;
    }

    private static List<String> features() {
        List<String> out = new ArrayList<>();
        for (Feature f : Feature.values()) {
            out.add((f.on() ? "[on]  " : "[off] ") + f.id + ": " + f.description);
        }
        out.add("Hooks: " + rip.antimatter.core.HookAudit.summary());
        return out;
    }

    private static void debugText(CustomizeGuiOverlayEvent.DebugText e) {
        if (!Feature.PROBE.on()) {
            return;
        }
        // Above vanilla's targeted block, fluid and entity sections: those change length with what the
        // crosshair is on, so lines below them would jump around.
        List<String> right = e.getRight();
        int at = right.size();
        for (int i = 0; i < right.size(); i++) {
            String line = right.get(i);
            if (line != null && (line.contains("Targeted Block") || line.contains("Targeted Fluid")
                    || line.contains("Targeted Entity"))) {
                at = i > 0 && right.get(i - 1).isEmpty() ? i - 1 : i;
                break;
            }
        }
        List<String> own = new ArrayList<>(F3.lines());
        own.add(0, "");
        if (at < right.size() && !right.get(at).isEmpty()) own.add("");
        right.addAll(at, own);
    }
}
