package rip.antimatter.client;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import rip.antimatter.boot.BootClock;
import rip.antimatter.boot.StitchFast;
import rip.antimatter.capes.CapeScreen;
import rip.antimatter.capes.PlayerCapes;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.HookAudit;
import rip.antimatter.core.Live;
import rip.antimatter.frame.FrameTimeline;
import rip.antimatter.frame.Metronome;
import rip.antimatter.frame.MotionClock;
import rip.antimatter.frame.MouseHooks;
import rip.antimatter.gui.InstantKeys;
import rip.antimatter.hud.FpsOverlay;
import rip.antimatter.machine.Machine;
import rip.antimatter.machine.ThreadHygiene;
import rip.antimatter.memory.Memory;
import rip.antimatter.model.FastModel;
import rip.antimatter.modern.AnimatedSprites;
import rip.antimatter.modern.Barriers;
import rip.antimatter.modern.CloudsAhead;
import rip.antimatter.modern.Crowd;
import rip.antimatter.mesher.Mesher;
import rip.antimatter.modern.Cube;
import rip.antimatter.modern.Direct;
import rip.antimatter.modern.Occlusion;
import rip.antimatter.modern.MapPages;
import rip.antimatter.modern.WeatherColumns;
import rip.antimatter.modern.GuiItems;
import rip.antimatter.modern.GuiLayers;
import rip.antimatter.modern.GuiPieces;
import rip.antimatter.modern.GuiText;
import rip.antimatter.modern.ParticleQuads;
import rip.antimatter.modern.ParticleSheet;
import rip.antimatter.modern.QueueLane;
import rip.antimatter.modern.QueueTimes;
import rip.antimatter.modern.Repeats;
import rip.antimatter.modern.Sidebar;
import rip.antimatter.modern.SectionDraws;
import rip.antimatter.modern.Shaders;
import rip.antimatter.plain.Archive;
import rip.antimatter.modern.SkyLast;
import rip.antimatter.modern.TextCache;
import rip.antimatter.plain.LeftOut;
import rip.antimatter.probe.Forensics;
import rip.antimatter.probe.Probe;
import rip.antimatter.probe.Watch;
import rip.antimatter.scale.RenderScale;
import rip.antimatter.terrain.LeafCulling;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/** Wires the client side of this version together. */
public final class ClientSetup {
    /** What the renderer classes of this version say about themselves in /antimatter render. */
    private static final List<Supplier<String>> RENDER = List.of(SectionDraws::stats, rip.antimatter.land.Land::stats, rip.antimatter.modern.WaterSheets::stats, Occlusion::stats, Direct::stats, SkyLast::stats, Cube::stats, Mesher::stats, Crowd::stats, rip.antimatter.modern.Relay::stats, rip.antimatter.modern.Unseen::stats, rip.antimatter.modern.ItemSheet::stats, rip.antimatter.modern.Resting::stats, FastModel::stats, Barriers::stats,
            QueueTimes::stats, QueueLane::stats, Repeats::stats,
            Shaders::stats, ParticleQuads::stats, MapPages::stats, CloudsAhead::stats, AnimatedSprites::stats, WeatherColumns::stats, ParticleSheet::stats, TextCache::stats, InstantKeys::stats, rip.antimatter.frame.Smooth::stats,
            MotionClock::stats, Metronome::stats, MouseHooks::stats);
    /** What the parts of the interface say about themselves in /antimatter interface. */
    private static final List<Supplier<String>> INTERFACE = List.of(rip.antimatter.modern.GuiFrame::stats, GuiText::stats, GuiPieces::stats, GuiLayers::stats, GuiItems::stats, Sidebar::stats, rip.antimatter.fx.VisualOrder::stats);
    private static int capeTicks;

    private ClientSetup() {
    }

    public static void init(IEventBus bus) {
        rip.antimatter.early.G1Room.apply(); // most launchers start this version on ZGC, some on G1
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, e -> register(e.getDispatcher()));
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> rip.antimatter.bench.Bench.tick());
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre.class, e -> rip.antimatter.bench.Bench.beforeFrame());
        // First start in this instance: the recommended video settings for this device, once.
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> DeviceSettings.tick());
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> RivalsNotice.tick());
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> rip.antimatter.land.Land.tick());
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> Live.tick());
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> rip.antimatter.capes.TabStars.tick());
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> rip.antimatter.discord.Discord.tick());
        bus.addListener(net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent.class, e -> e.register(ZoomKey.make()));
        Live.after = f -> {
            Minecraft mc = Minecraft.getInstance();
            if (f == Feature.TAB_STAR) rip.antimatter.capes.TabStars.switched();
            if (f == Feature.LEAF_CULL) LeafCulling.changed(mc);
            // which blocks hide what is behind them is written down while a section is built
            else if (f == Feature.ENTITY_CULL && f.on() && mc.level != null && Feature.SECTION_LISTS.on()) SectionDraws.again();
        };
        bus.addListener(RegisterGuiLayersEvent.class, e -> e.registerAboveAll(Identifier.fromNamespaceAndPath("antimatter", "fps"), FpsOverlay::render));
        NeoForge.EVENT_BUS.addListener(ScreenEvent.Init.Post.class, CapeScreen::attach);
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> {
            if (Config.showCapes && ++capeTicks >= 200) {
                capeTicks = 0;
                PlayerCapes.prune();
            }
        });
        // With a mod loader classes are patched while they load: hooks that arrive late are counted here, before a frame.
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre.class, e -> HookAudit.drain());
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.TagsUpdatedEvent.class, e -> Mesher.newTags());
        ThreadHygiene.start();
        Archive.check();
        rip.antimatter.frame.Smooth.init();
        rip.antimatter.memory.MemoryClient.init();
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, e -> ThreadHygiene.playing(true));
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> ThreadHygiene.playing(false));
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("antimatter")
                .executes(c -> say(c, stats()))
                .then(Commands.literal("machine").executes(c -> say(c, Machine.lines())))
                .then(Commands.literal("boot").executes(c -> {
                    List<String> l = new ArrayList<>(BootClock.lines());
                    l.add(Archive.stats());
                    l.add(StitchFast.report());
                    return say(c, l);
                }))
                .then(Commands.literal("stalls").executes(c -> say(c, Forensics.report(10))))
                .then(Commands.literal("features").executes(c -> say(c, features())))
                .then(Commands.literal("memory").executes(c -> say(c, Memory.lines())))
                .then(Commands.literal("light").executes(c -> say(c, rip.antimatter.light.LightStats.lines())))
                .then(Commands.literal("interface").executes(c -> say(c, INTERFACE.stream().map(Supplier::get).toList())))
                .then(Commands.literal("render").executes(c -> say(c, RENDER.stream().map(Supplier::get).toList())))
                .then(Commands.literal("scale").executes(c -> say(c, RenderScale.lines())))
                .then(Commands.literal("reset").executes(c -> {
                    Probe.reset();
                    Forensics.clear();
                    return say(c, List.of("Stats cleared"));
                })));
    }

    private static int say(CommandContext<CommandSourceStack> c, List<String> lines) {
        Watch.look(); // any /antimatter command counts as looking: the probes collect for the next 5 minutes
        for (String l : lines) c.getSource().sendSystemMessage(Component.literal(l));
        return 1;
    }

    public static List<String> stats() {
        Probe.Stats s = Probe.stats(Probe.N - 1);
        List<String> out = new ArrayList<>();
        if (s.frames() < 10) out.add("Antimatter measures only while you look: collecting frame numbers now, ask again in a few seconds.");
        out.add(String.format(Locale.ROOT, "Antimatter, last %d frames: %.0f FPS, 1%% low %.0f, 0.1%% low %.0f", s.frames(), s.fps(), s.low1(), s.low01()));
        out.add(s.smooth().line());
        out.add(String.format(Locale.ROOT, "Motion against the display: %.1f%% off with the game's timing, %.1f%% with Antimatter's (%s)", s.judderVanilla() * 100, s.judderOurs() * 100, MotionClock.modeName()));
        out.add(String.format(Locale.ROOT, "Tick frames cost %.2f ms against %.2f ms plain", FrameTimeline.tickCost() / 1e6, FrameTimeline.plainCost() / 1e6));
        out.add(String.format(Locale.ROOT, "CPU %.2f ms, GPU %.2f ms, render thread allocates %.0f KB per frame", s.cpuMs(), s.gpuMs(), s.allocKbPerFrame()));
        out.add(ThreadHygiene.line());
        return out;
    }

    private static List<String> features() {
        List<String> out = new ArrayList<>();
        for (Feature f : LeftOut.here()) out.add((f.on() ? "[on]  " : "[off] ") + f.id + ": " + f.description);
        out.add("Hooks: " + HookAudit.summary());
        return out;
    }
}
