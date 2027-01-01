package rip.antimatter.scale;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import rip.antimatter.api.ShaderBridge;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;
import rip.antimatter.early.HardwareDefaults;
import rip.antimatter.machine.Machine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * {@code render.scale}: the world is drawn into a target of its own ({@code world}), smaller than the window, and
 * brought to the window's size before the hand. The hand, the interface, menus, their blur, post effects
 * and screenshots work on the full size main target as always.
 *
 * <p>While {@code LevelRenderer.render} runs, {@code GameRenderer.mainRenderTarget()} answers {@code world}. The game
 * derives every other target of the world from that one's size (sky, water mask, clouds, the transparency targets), and
 * land behind land takes its size from the pass itself, so all of them fit without a word from here. Only the outlines of
 * glowing things keep the window's size: they are laid over the finished picture and stay sharp.
 *
 * <p>The colour goes up in one pass ({@link Upscale}). The depth is not needed afterwards, because the game clears it for
 * the hand; only while a post effect reads the world's depth it goes along. At 100 percent nothing here runs.
 *
 * <p>The choice (which percent, and why) follows the same rules as on every other version: a launch override, the
 * Benchmark's session value, the player's value, then Auto (a measured value, the table of this device, adaptive on
 * integrated graphics).
 */
public final class RenderScale {
    private static Boolean dh;

    /** The thread that draws the world into {@link #world} now, else null. Only it gets that target as the main one. */
    private static volatile Thread drawing;
    private static TextureTarget world;
    private static RenderTarget real;
    /** Benchmark session value in percent (0: none), never saved. */
    private static volatile int session;

    private static String lastWhy = "";
    private static int lastPercent = -1;
    private static String lastSource = "";
    private static String status = "Render scale: no world frame yet";
    private static long copies, depths;

    private static Properties measured;
    private static String measuredKey;

    /** The GPU frame time above which Auto lowers the scale. */
    static final double ADAPTIVE_MS = AdaptiveScale.DEFAULT_THRESHOLD_MS;
    private static final AdaptiveScale ADAPT = new AdaptiveScale();
    private static final AdaptiveDriver PLAIN_DRIVER = new AdaptiveDriver(ADAPT, "", false, 0);

    /** The GPU frame time above which pack Auto lowers. */
    static final double PACK_ADAPTIVE_MS = AdaptiveScale.PACK_THRESHOLD_MS;
    private static final AdaptiveScale PACK_ADAPT = AdaptiveScale.forPacks(true);
    private static final AdaptiveDriver PACK_DRIVER = new AdaptiveDriver(PACK_ADAPT, " (shader pack)", true, 1);
    /** The lowest pack scale the shader add-on declared it draws (50 until an add-on that goes lower says so). */
    private static volatile int packFloorDeclared = 50;

    private RenderScale() {
    }

    // ---------------------------------------------------------------- choice

    /** The scale in percent per axis (100: off) for the plain world ({@code pack} false) or a shader pack. */
    public static int percent(boolean pack) {
        if (!Feature.RENDER_SCALE.on() || Config.safeMode()) return 100;
        int s = session;
        if (s > 0) return s;
        String mode = Config.renderScaleMode;
        if (!"auto".equals(mode)) {
            try {
                return clampPercent(Integer.parseInt(mode));
            } catch (NumberFormatException bad) {
                return 100;
            }
        }
        return auto(pack);
    }

    /** What Auto picks on this device: a Benchmark measurement, else the adaptive state, else the hardware table. */
    public static int auto(boolean pack) {
        int m = measured(pack);
        int table = table(pack);
        if (pack) {
            int base = useMeasured(true, m, table) ? m : table;
            return packAdaptiveApplies(base) && PACK_ADAPT.lowered() ? packFloor() : base;
        }
        if (useMeasured(false, m, table)) return m;
        if (adaptiveApplies(table)) return ADAPT.percent();
        return table;
    }

    private static int packBase() {
        int m = measured(true), table = table(true);
        return useMeasured(true, m, table) ? m : table;
    }

    static int packFloor() {
        return Math.max(AdaptiveScale.PACK_FLOOR, packFloorDeclared);
    }

    /** Shader add-on: the lowest scale in percent it draws a pack at. */
    public static void declarePackFloor(int percent) {
        packFloorDeclared = Math.max(AdaptiveScale.PACK_FLOOR, Math.min(100, percent));
    }

    private static boolean packAdaptiveApplies(int base) {
        return base <= 50 && base > packFloor() && table(false) < 100 && Feature.PROBE.on() && !distantHorizons();
    }

    /** Whether Auto for shader packs is adaptive on this device. */
    public static boolean packAdaptiveOnDevice() {
        return packAdaptiveApplies(packBase());
    }

    private static boolean packAdaptiveInUse() {
        return choosesAuto() && packActive() && packAdaptiveOnDevice();
    }

    private static boolean choosesAuto() {
        return Feature.RENDER_SCALE.on() && !Config.safeMode() && session == 0 && "auto".equals(Config.renderScaleMode);
    }

    /** The shader add-on draws the world and scales it by itself. */
    private static boolean packActive() {
        return ShaderBridge.packActive();
    }

    private static int table(boolean pack) {
        HardwareDefaults h = Config.hardware();
        return clampPercent(pack ? h.packScale() : h.worldScale());
    }

    /** Auto adapts plain drawing where the table lowers the scale (integrated graphics) and the GPU's time is known. */
    private static boolean adaptiveApplies(int table) {
        return table < 100 && Feature.PROBE.on();
    }

    /** Whether Auto for plain drawing is adaptive on this device (no Benchmark measurement replaces it). */
    public static boolean adaptiveOnDevice() {
        int table = table(false);
        return !useMeasured(false, measured(false), table) && adaptiveApplies(table);
    }

    private static boolean adaptiveInUse() {
        return choosesAuto() && !packActive() && adaptiveOnDevice();
    }

    /** Frame begin: whether frame {@code n} gets GPU time marks for adaptive Auto (one frame in ten while in use). */
    public static boolean adaptiveTimingDue(long n) {
        if (!AdaptiveScale.timed(n) || Minecraft.getInstance().level == null) return false;
        return adaptiveInUse() || packAdaptiveInUse();
    }

    private static void adaptiveFrame(Minecraft mc, boolean zoomed) {
        if (adaptiveInUse()) PLAIN_DRIVER.frame(mc, zoomed, 100, table(false), ADAPTIVE_MS);
        else PLAIN_DRIVER.idle();
        if (packAdaptiveInUse()) PACK_DRIVER.frame(mc, zoomed, packBase(), packFloor(), PACK_ADAPTIVE_MS);
        else PACK_DRIVER.idle();
    }

    /** A measured full resolution for plain drawing does not replace a lower table value (see the shared rule). */
    static boolean useMeasured(boolean pack, int measured, int table) {
        if (measured <= 0) return false;
        return pack || measured < 100 || table >= 100;
    }

    /** Scale factor per axis of a percent (66 is two thirds). */
    public static float factor(int percent) {
        return percent == 66 ? 2f / 3f : percent / 100f;
    }

    /** The shader pack scale for the add-on: 1 when the feature is off or in safe mode. */
    public static float packFactor() {
        return factor(percent(true));
    }

    /** Benchmark: a session value in percent for both paths, 0 clears it. Never saved. */
    public static void sessionOverride(int percent) {
        session = percent <= 0 ? 0 : clampPercent(percent);
        Log.info("Render scale: Benchmark session value " + (session == 0 ? "cleared" : session + "%"));
    }

    private static String source() {
        if (session > 0) return "Benchmark";
        return "auto".equals(Config.renderScaleMode) ? "auto" : "set";
    }

    private static String autoReason(boolean pack) {
        if (useMeasured(pack, measured(pack), table(pack))) return "measured by the Benchmark";
        return deviceReason() + ((pack ? packAdaptiveOnDevice() : adaptiveOnDevice()) ? ", adaptive" : "");
    }

    /** The class of the graphics device the tables go by, as a reason for status lines. */
    static String deviceReason() {
        return switch (HardwareDefaults.classOf(Machine.gpuKind, Machine.glVendor, Machine.glRenderer)) {
            case IGPU_MID -> "integrated graphics, mid class";
            case IGPU_LOW -> "integrated graphics, low class";
            case NONE -> switch (Machine.gpuKind) {
                case DISCRETE -> HardwareDefaults.entryDiscrete(Machine.gpuKind, Machine.glRenderer, Machine.vramKb) ? "discrete graphics, entry class" : "discrete graphics";
                case SOFTWARE -> "software renderer";
                case INTEGRATED -> "integrated graphics, high class";
                case UNKNOWN -> "unknown graphics device";
            };
        };
    }

    // ---------------------------------------------------------------- frame

    /** Null when the world may be drawn scaled this frame, else the reason it is not. */
    private static String blocker(int percent, boolean panorama, RenderTarget main, int width, int height) {
        if (percent == 100 && !AntiAlias.wanted()) return "100%";
        if (packActive()) return "a shader pack is active, Antimatter Shaders scales it";
        if (distantHorizons()) return "Distant Horizons is installed";
        if (panorama) return "panorama";
        if (width <= 0 || height <= 0) return "minimized window";
        if (main.width != width || main.height != height) return "the main target differs from the window";
        return null;
    }

    /** How wide the world of this frame will be drawn, or 0 when it goes right into the game's own picture. */
    static int width(RenderTarget main, CameraRenderState camera, int width, int height) {
        int p = percent(false);
        return blocker(p, camera.isPanoramicMode, main, width, height) == null ? width(main, p) : 0;
    }

    private static int width(RenderTarget main, int percent) {
        return Math.clamp(Math.round(main.width * factor(percent)), 1, RenderSystem.getDevice().getDeviceInfo().limits().maxTextureSize());
    }

    static int height(RenderTarget main, int width) {
        return Math.clamp((int) Math.round((double) width * main.height / main.width), 1, RenderSystem.getDevice().getDeviceInfo().limits().maxTextureSize());
    }

    /** Before the world is drawn. True: it goes into the scaled target until {@link #finish}. */
    public static boolean begin(RenderTarget main, CameraRenderState camera, int width, int height) {
        drawing = null;
        if (!Feature.RENDER_SCALE.on() && !AntiAlias.wanted()) {
            if (world != null) release();
            return false;
        }
        try {
            adaptiveFrame(Minecraft.getInstance(), camera.isPanoramicMode);
            int p = percent(false);
            String why = blocker(p, camera.isPanoramicMode, main, width, height);
            if (why != null) {
                if (world != null) release();
                note(p, why, 0, 0, 0, 0);
                return false;
            }
            int sw = width(main, p), sh = height(main, sw);
            if (world == null) world = new TextureTarget("Antimatter scaled world", sw, sh, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
            else if (world.width != sw || world.height != sh) world.resize(sw, sh);
            real = main;
            drawing = Thread.currentThread();
            note(p, null, sw, sh, main.width, main.height);
            return true;
        } catch (Throwable t) {
            drawing = null;
            Guard.fail(Feature.RENDER_SCALE, t);
            return false;
        }
    }

    /** The world is finished: up to the window's size. {@code depth}: a post effect of this frame may read the world's depth. */
    public static void finish(boolean depth, CameraRenderState camera, float rain) {
        if (drawing == null) return;
        drawing = null;
        RenderTarget main = real;
        real = null;
        try {
            if (!AntiAlias.finish(world, main, camera, rain)) Upscale.color(world, main);
            if (depth) {
                Upscale.depth(world, main);
                depths++;
            }
            copies++;
        } catch (Throwable t) {
            Guard.fail(Feature.RENDER_SCALE, t);
        }
    }

    /** Drawing the world threw: the next frame starts clean. */
    public static void abort() {
        drawing = null;
        real = null;
    }

    /** What the game's main target is for whoever asks: the scaled one only for the thread that draws the world, while it does. */
    public static RenderTarget main(RenderTarget main) {
        Thread t = drawing;
        return t != null && t == Thread.currentThread() ? world : main;
    }

    private static void release() {
        AntiAlias.free();
        world.destroyBuffers();
        world = null;
    }

    /** The game closes: everything of ours on the graphics device goes. */
    public static void close() {
        if (world != null) release();
        Upscale.close();
        AntiAlias.close();
    }

    // ---------------------------------------------------------------- status

    private static int lastSw, lastSh, lastW, lastH;

    private static void note(int percent, String why, int sw, int sh, int w, int h) {
        String src = source();
        String key = why == null ? "" : why;
        boolean change = percent != lastPercent || !key.equals(lastWhy) || !src.equals(lastSource);
        if (!change && sw == lastSw && sh == lastSh && w == lastW && h == lastH) return;
        lastSw = sw;
        lastSh = sh;
        lastW = w;
        lastH = h;
        String reason = "auto".equals(src) ? autoReason(false) : src.equals("set") ? "chosen in Video Settings" : src;
        if (why == null) status = String.format(Locale.ROOT, "Render scale: %s %d%% (%s; %dx%d of %dx%d)", src, percent, reason, sw, sh, w, h);
        else if ("100%".equals(why)) status = "Render scale: " + src + ("auto".equals(src) && adaptiveOnDevice() ? " 100%" : " off") + " (" + reason + ")";
        else status = "Render scale: " + src + " " + percent + "% inactive (" + why + ")";
        if (change) {
            lastPercent = percent;
            lastWhy = key;
            lastSource = src;
            Log.info(status);
        }
    }

    private static String current() {
        if (Feature.RENDER_SCALE.on()) return status;
        return Guard.blocked(Feature.RENDER_SCALE) ? "Render scale: off for this session" : "Render scale: off";
    }

    /** For /antimatter scale. */
    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add(current());
        out.add(String.format(Locale.ROOT, "Auto on this device: plain %d%%, shader packs %d%% (%s)", auto(false), auto(true), autoReason(false)));
        if (adaptiveOnDevice()) {
            out.add(String.format(Locale.ROOT, "Adaptive Auto: %d%%%s, GPU median %.2f ms over %d samples, lowers above %.2f ms, returns below %.2f ms"
                            + " estimated at full resolution, %d changes, cooldown %d s", ADAPT.percent(), adaptiveInUse() ? "" : " (not in use)",
                    ADAPT.medianMs(), ADAPT.samples(), ADAPTIVE_MS, AdaptiveScale.RETURN_FRACTION * ADAPTIVE_MS, PLAIN_DRIVER.switches, ADAPT.cooldownNs() / AdaptiveScale.SECOND));
        }
        out.add("Setting: " + (Feature.RENDER_SCALE.on() ? Config.renderScaleMode : "off") + (session > 0 ? ", Benchmark session " + session + "%" : ""));
        out.add(String.format(Locale.ROOT, "Frames brought to the window's size: %d, %d of them with depth", copies, depths));
        out.add(Sharpen.line());
        out.add(AntiAlias.line());
        return out;
    }

    // ---------------------------------------------------------------- Benchmark measurements

    private static synchronized int measured(boolean pack) {
        String key = Machine.glRenderer;
        if (key == null || key.equals("?")) return 0;
        Properties p = measuredFile();
        if (p == null) return 0;
        try {
            int v = Integer.parseInt(p.getProperty(key + (pack ? ".pack" : ".plain"), "0").trim());
            return v <= 0 ? 0 : clampPercent(v);
        } catch (NumberFormatException bad) {
            return 0;
        }
    }

    private static Properties measuredFile() {
        if (measured != null && Machine.glRenderer != null && Machine.glRenderer.equals(measuredKey)) return measured;
        Path dir = Config.dir();
        if (dir == null) return null;
        measuredKey = Machine.glRenderer;
        measured = new Properties();
        Path file = dir.resolve("antimatter-renderscale.properties");
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file)) {
                measured.load(r);
            } catch (IOException | IllegalArgumentException e) {
                Log.warn("Could not read " + file + ": " + e);
            }
        }
        return measured;
    }

    /** Benchmark: store the scales it measured for this renderer (percent, 100 = off). Auto prefers them. */
    public static synchronized void storeMeasured(int plain, int pack) {
        String key = Machine.glRenderer;
        if (key == null || key.equals("?")) return;
        Properties p = measuredFile();
        Path dir = Config.dir();
        if (p == null || dir == null) return;
        p.setProperty(key + ".plain", Integer.toString(clampPercent(plain)));
        p.setProperty(key + ".pack", Integer.toString(clampPercent(pack)));
        p.setProperty(key + ".driver", String.valueOf(Machine.driver));
        var win = Minecraft.getInstance().getWindow();
        p.setProperty(key + ".window", win.getWidth() + "x" + win.getHeight());
        p.setProperty(key + ".date", java.time.LocalDate.now().toString());
        Path file = dir.resolve("antimatter-renderscale.properties");
        try (Writer w = Files.newBufferedWriter(file)) {
            p.store(w, "Antimatter render scale measured by the Benchmark, per graphics renderer");
        } catch (IOException e) {
            Log.warn("Could not write " + file + ": " + e);
        }
        Log.info("Render scale: Benchmark measured plain " + plain + "%, shader packs " + pack + "% for " + key);
    }

    // ---------------------------------------------------------------- helpers

    static int clampPercent(int p) {
        return Math.clamp(p, 50, 100);
    }

    private static boolean distantHorizons() {
        if (dh == null) {
            try {
                dh = net.neoforged.fml.ModList.get() != null && net.neoforged.fml.ModList.get().isLoaded("distanthorizons");
            } catch (Throwable t) {
                dh = false;
            }
        }
        return dh;
    }
}
