package rip.antimatter.bench;

import rip.antimatter.early.Say;
import rip.antimatter.machine.Machine;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import net.minecraft.SharedConstants;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;

/** What the benchmark needs from Minecraft 26.4.1. Render thread. */
public final class BenchGame {
    /** What holds frames back. {@code idle}: this version slows down when nobody touches the mouse for a minute. */
    public record Limits(boolean vsync, int maxFps, String idle) {
        static final Limits NONE = new Limits(false, 260, "minimized");
    }

    private BenchGame() {
    }

    public static Screen screen(Minecraft mc) {
        return mc.gui.screen();
    }

    public static void show(Minecraft mc, Screen s) {
        mc.gui.setScreen(s);
    }

    /** Nothing covers the world and nothing is loading. */
    static boolean free(Minecraft mc) {
        return mc.level != null && mc.player != null && mc.gui.screen() == null && mc.gui.overlay() == null;
    }

    static boolean covered(Minecraft mc) {
        return mc.gui.overlay() != null;
    }

    static void create(Minecraft mc, String id, long seed) {
        var level = new LevelSettings(id, GameType.SPECTATOR, new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), false, WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(id, level, new WorldOptions(seed, true, false), WorldPresets::createNormalWorldDimensions, new TitleScreen());
    }

    static void leave(Minecraft mc, String words) {
        if (mc.level == null) return;
        mc.level.disconnect(Component.literal(Say.t(words)));
        mc.disconnect(new GenericMessageScreen(Component.literal(Say.t(words))), false);
        mc.gui.setScreen(new TitleScreen());
    }

    /** The folder of the world one is in, when it is one's own; else null. */
    static String own(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        return server == null ? null : server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
    }

    public static void open(Minecraft mc, String id) {
        mc.createWorldOpenFlows().openWorld(id, () -> mc.gui.setScreen(new TitleScreen()));
    }

    static Path saves(Minecraft mc) {
        return mc.getLevelSource().getBaseDir();
    }

    static Limits limits(Minecraft mc) {
        return new Limits(mc.options.enableVsync().get(), mc.options.framerateLimit().get(), mc.options.inactivityFpsLimit().get().getSerializedName());
    }

    static void limits(Minecraft mc, Limits l) {
        if (mc.options.enableVsync().get() != l.vsync) mc.options.enableVsync().set(l.vsync);
        if (mc.options.framerateLimit().get() != l.maxFps) mc.options.framerateLimit().set(l.maxFps);
        for (var i : InactivityFpsLimit.values()) if (i.getSerializedName().equals(l.idle) && mc.options.inactivityFpsLimit().get() != i) mc.options.inactivityFpsLimit().set(i);
    }

    static void eye(Minecraft mc, double[] e) {
        var p = mc.player;
        p.setDeltaMovement(0, 0, 0);
        p.setPos(e[0], e[1], e[2]);
        p.xo = p.xOld = e[0];
        p.yo = p.yOld = e[1];
        p.zo = p.zOld = e[2];
        p.yRotO = (float) e[3];
        p.setYRot((float) e[3]);
        p.xRotO = (float) e[4];
        p.setXRot((float) e[4]);
    }

    /** A file of the game itself, whatever resource packs are on. */
    static InputStream vanilla(Minecraft mc, String path) throws IOException {
        var file = mc.getVanillaPackResources().fullResources().getResource(PackType.CLIENT_RESOURCES, Identifier.withDefaultNamespace(path));
        if (file == null) throw new IOException(path);
        return file.get();
    }

    public static String version() {
        return SharedConstants.getCurrentVersion().name();
    }

    static String driver() {
        return Machine.driver;
    }

    /** Any thread. */
    static String processor() {
        return net.minecraft.client.gui.components.debug.DebugEntrySystemSpecs.getCpuInfo();
    }

    /** With whatever the system has for it. */
    public static void read(Path file) {
        com.mojang.blaze3d.Blaze3D.openPath(file);
    }

    static String api() {
        return Machine.backend;
    }

    static String quality(Minecraft mc) {
        return mc.options.graphicsPreset().get().name();
    }
}
