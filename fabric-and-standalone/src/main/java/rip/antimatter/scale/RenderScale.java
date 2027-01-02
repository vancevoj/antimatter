package rip.antimatter.scale;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import rip.antimatter.api.ShaderBridge;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;
import rip.antimatter.early.HardwareDefaults;
import rip.antimatter.gpu.gl.GlGuest;
import rip.antimatter.machine.Machine;
import rip.antimatter.present.GpuSpan;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;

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
 * {@code render.scale} (T3): the world renders into a smaller copy of the main target ({@code world}) and is scaled up
 * onto the real main target before the hand, so the hand, the HUD, menus, screen effects, screenshots, the display-rate
 * camera and frame generation all see a full size main target that holds an upscaled world.
 *
 * <p>While the level renders, {@code Minecraft.getMainRenderTarget()} returns {@code world}, never outside that span.
 * Minecraft's own direct uses of its field (the frame's bind and clear, resizes, the final blit) keep the real target.
 * At the {@code hand} point (and at the end of {@code renderLevel} if that point was not reached) colour is copied with
 * linear filtering (or upscaled with sharpening, see {@link Sharpen}) and depth (and stencil when both targets have it) by nearest texel, then the real main is bound with
 * its full viewport. Nothing here runs a GL call while the scale is 100 percent or a gate blocks it.
 *
 * <p>Steps aside (status line says why) for: shader packs (the add-on scales those itself), Fabulous graphics (the
 * transparency chain composites into the real main target), Distant Horizons, panorama and huge screenshots, zoomed
 * renders, a direct present frame and a main target that is not the window's size. A mod that sets a window sized
 * viewport on the scaled target or binds a cached main target turns it off for the session after three frames.
 */
public final class RenderScale {
    /** Percent choices per axis, 66 meaning two thirds. */
    public static final int[] STEPS = {100, 90, 75, 66, 50};
    private static final int FOREIGN_FRAMES = 3;

    /** Distant Horizons installed (looked up at the first level frame, when the mod list is complete). */
    private static Boolean dh;
    static final GpuSpan SPAN = new GpuSpan();

    /** The getter returns {@link #world} while this is set. Render thread only. */
    public static boolean swapped;
    private static TextureTarget world;
    private static RenderTarget real;
    private static boolean checkCopy;
    private static boolean inOwn;
    /** Benchmark session value in percent (0: none), never saved. */
    private static volatile int session;

    private static boolean frameForeign;
    private static int foreignFrames;
    private static String foreignWhy;

    private static String lastWhy = "";
    private static int lastPercent = -1;
    private static String lastSource = "";
    private static String status = "Render scale: no world frame yet";
    private static long copies, deadDepth;
    private static Boolean handOwned;
    private static rip.antimatter.events.FastBus.Registrations handStages;
    private static final net.neoforged.neoforge.client.GlStateBackup CACHE = new net.neoforged.neoforge.client.GlStateBackup();
    private static long cachedReads, directCovers;

    private static Properties measured;
    private static String measuredKey;

    /** The GPU frame time above which Auto lowers the scale. */
    static final double ADAPTIVE_MS = AdaptiveScale.DEFAULT_THRESHOLD_MS;
    private static final AdaptiveScale ADAPT = new AdaptiveScale();
    private static final AdaptiveDriver PLAIN_DRIVER = new AdaptiveDriver(ADAPT, "", false, 0);

    /** The GPU frame time above which pack Auto lowers. */
    static final double PACK_ADAPTIVE_MS = AdaptiveScale.PACK_THRESHOLD_MS;
    private static final AdaptiveScale PACK_ADAPT = AdaptiveScale.forPacks();
    /** The pack consumer reads the scale at its own level frame start, possibly before this frame's decision: lag 1. */
    private static final AdaptiveDriver PACK_DRIVER = new AdaptiveDriver(PACK_ADAPT, " (shader pack)", true, 1);
    /** The lowest pack scale the shader add-on declared it renders (50 until an add-on that goes lower says so). */
    private static volatile int packFloorDeclared = 50;

    private RenderScale() {
    }

    // ---------------------------------------------------------------- choice

    /**
     * The scale in percent per axis (100: off) for the plain world ({@code pack} false) or a shader pack. The
     * Benchmark's session value, then the player's value, then Auto (a measured value, then the hardware table).
     */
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

    /**
     * What Auto picks on this device: a Benchmark measurement for this renderer, else for plain rendering on integrated
     * graphics the adaptive state (100 percent, or the table value while the GPU is the limit), else the hardware table.
     */
    public static int auto(boolean pack) {
        int m = measured(pack);
        int table = table(pack);
        if (pack) {
            // a Benchmark measurement (else the table) is the high value; adaptive Auto may lower it (packBase, the driver)
            int base = useMeasured(true, m, table) ? m : table;
            return packAdaptiveApplies(base) && PACK_ADAPT.lowered() ? packFloor() : base;
        }
        if (useMeasured(false, m, table)) return m;
        if (adaptiveApplies(table)) return ADAPT.percent();
        return table;
    }

    /** Auto's fixed value for shader packs on this device (a Benchmark measurement, else the table). */
    private static int packBase() {
        int m = measured(true), table = table(true);
        return useMeasured(true, m, table) ? m : table;
    }

    /** The reduced scale of adaptive pack Auto: {@link AdaptiveScale#PACK_FLOOR}, or higher if the add-on cannot go lower. */
    static int packFloor() {
        return Math.max(AdaptiveScale.PACK_FLOOR, packFloorDeclared);
    }

    /** Shader add-on: the lowest scale in percent it renders a pack at. Values under {@link AdaptiveScale#PACK_FLOOR} count as it. */
    public static void declarePackFloor(int percent) {
        packFloorDeclared = Math.max(AdaptiveScale.PACK_FLOOR, Math.min(100, percent));
    }

    /**
     * Whether Auto adapts shader packs on this device from {@code base}: the device is integrated
     * graphics (the plain table reduces the scale), Auto's value is at most 50 percent and above the add-on's floor,
     * Distant Horizons is absent (the add-on renders at full size while it draws), and GPU frame timing is available.
     */
    private static boolean packAdaptiveApplies(int base) {
        if (base > 50 || base <= packFloor() || table(false) >= 100 || !Feature.PROBE.on()) return false;
        if (rip.antimatter.frame.GpuTimer.checked() && !rip.antimatter.frame.GpuTimer.supported()) return false;
        if (dh == null) dh = isLoaded("distanthorizons");
        return !dh;
    }

    /** Whether Auto for shader packs is adaptive on this device. */
    public static boolean packAdaptiveOnDevice() {
        return packAdaptiveApplies(packBase());
    }

    /** Whether the shader pack's scale comes from adaptive Auto right now. */
    private static boolean packAdaptiveInUse() {
        return Feature.RENDER_SCALE.on() && !Config.safeMode() && session == 0
                && "auto".equals(Config.renderScaleMode) && ShaderBridge.packActive() && packAdaptiveOnDevice();
    }

    private static int table(boolean pack) {
        HardwareDefaults h = Config.hardware();
        return clampPercent(pack ? h.packScale() : h.worldScale());
    }

    /**
     * Whether Auto adapts plain rendering on this device: the table reduces the scale (integrated
     * graphics; discrete graphics keep the table), and GPU frame timing is available (else the fixed table value).
     */
    private static boolean adaptiveApplies(int table) {
        return table < 100 && Feature.PROBE.on()
                && !(rip.antimatter.frame.GpuTimer.checked() && !rip.antimatter.frame.GpuTimer.supported());
    }

    /** Whether Auto for plain rendering is adaptive on this device (no Benchmark measurement replaces it). */
    public static boolean adaptiveOnDevice() {
        int table = table(false);
        return !useMeasured(false, measured(false), table) && adaptiveApplies(table);
    }

    /** Whether the plain world's scale comes from adaptive Auto right now. */
    private static boolean adaptiveInUse() {
        return Feature.RENDER_SCALE.on() && !Config.safeMode() && session == 0
                && "auto".equals(Config.renderScaleMode) && !ShaderBridge.packActive() && adaptiveOnDevice();
    }

    /** Frame begin: whether frame {@code n} gets GPU timestamps for adaptive Auto (one frame in ten while in use). */
    public static boolean adaptiveTimingDue(long n) {
        if (!AdaptiveScale.timed(n)) return false;
        try {
            return (adaptiveInUse() || packAdaptiveInUse()) && Minecraft.getInstance().level != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Screenshot.grab: no adaptive change for a moment around a screenshot. */
    public static void onScreenshot() {
        AdaptiveDriver.onScreenshot();
    }

    /** Level frame start: feeds adaptive Auto (plain or shader pack) its GPU sample and lets it decide (render thread). */
    private static void adaptiveFrame(Minecraft mc, boolean zoomed) {
        if (adaptiveInUse()) {
            PLAIN_DRIVER.frame(mc, zoomed, 100, table(false), ADAPTIVE_MS);
        } else {
            PLAIN_DRIVER.idle();
        }
        if (packAdaptiveInUse()) {
            PACK_DRIVER.frame(mc, zoomed, packBase(), packFloor(), PACK_ADAPTIVE_MS);
        } else {
            PACK_DRIVER.idle();
        }
    }

    /**
     * Whether a Benchmark measurement replaces the hardware table. A measured full resolution for plain rendering does
     * not replace a reduced table value: the Benchmark ranks scales by the average frame rate of a short route, which
     * missed the clearly smoother play a small reduction gave on a power limited integrated GPU, so that cell stays.
     */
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
        if (!"auto".equals(Config.renderScaleMode)) return "set";
        return "auto";
    }

    private static String autoReason(boolean pack) {
        if (useMeasured(pack, measured(pack), table(pack))) return "measured by the Benchmark";
        if (!pack && adaptiveOnDevice()) return deviceReason() + ", adaptive";
        if (pack && packAdaptiveOnDevice()) return deviceReason() + ", adaptive";
        return deviceReason();
    }

    /** The graphics device class the hardware tables go by, as a reason for status lines. */
    static String deviceReason() {
        return switch (HardwareDefaults.classOf(Machine.gpuKind, Machine.glVendor, Machine.glRenderer)) {
            case IGPU_MID -> "integrated graphics, mid class";
            case IGPU_LOW -> "integrated graphics, low class";
            case NONE -> switch (Machine.gpuKind) {
                case DISCRETE -> HardwareDefaults.entryDiscrete(Machine.gpuKind, Machine.glRenderer, Machine.vramKb)
                        ? "discrete graphics, entry class" : "discrete graphics";
                case SOFTWARE -> "software renderer";
                case INTEGRATED -> "integrated graphics, high class";
                case UNKNOWN -> "unknown graphics device";
            };
        };
    }

    // ---------------------------------------------------------------- gates

    /** Null when the world may render scaled this frame, else the reason it does not. */
    private static String blocker(Minecraft mc, int percent, boolean zoomed) {
        if (percent >= 100 && !AntiAlias.wanted()) return Feature.RENDER_SCALE.on() ? "100%" : "off";
        if (ShaderBridge.packActive()) return "a shader pack is active, Antimatter Shaders scales it";
        if (Minecraft.useShaderTransparency()) return "Fabulous graphics";
        if (dh == null) dh = isLoaded("distanthorizons");
        if (dh) return "Distant Horizons is installed";
        if (zoomed || mc.gameRenderer.isPanoramicMode()) return "panorama or huge screenshot";
        int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
        if (w <= 0 || h <= 0) return "minimized window";
        RenderTarget main = mc.getMainRenderTarget();
        if (main.width != w || main.height != h) return "the main target differs from the window";
        if (rip.antimatter.present.DirectPresent.active) return "direct present frame";
        return null;
    }

    /** Whether the coming level frame will render scaled (direct present keeps the vanilla path then). */
    public static boolean wantsFrame() {
        if (!Feature.RENDER_SCALE.on() && !AntiAlias.wanted()) return false;
        try {
            Minecraft mc = Minecraft.getInstance();
            return blocker(mc, percent(false), false) == null;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------------------------------------------------------- frame

    /** GameRenderer.renderLevel HEAD: bind the scaled world target. */
    public static void beginLevel(boolean zoomed) {
        if (swapped) abort();
        if (!Feature.RENDER_SCALE.on() && !AntiAlias.wanted()) {
            if (world != null) release();
            return;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            adaptiveFrame(mc, zoomed);
            int p = percent(false);
            String why = blocker(mc, p, zoomed);
            if (why != null) {
                if (world != null) release();
                note(p, why, 0, 0, 0, 0);
                return;
            }
            RenderTarget main = mc.getMainRenderTarget();
            float f = factor(p);
            int w = main.width, h = main.height;
            int sw = Math.max(1, Math.min(w, Math.round(w * f)));
            int sh = Math.max(1, Math.min(h, (int) Math.round((double) sw * h / w)));
            ensure(main, sw, sh);
            real = main;
            frameForeign = false;
            swapped = true;
            inOwn = true;
            try {
                world.bindWrite(true);
            } finally {
                inOwn = false;
            }
            note(p, null, sw, sh, w, h);
        } catch (Throwable t) {
            swapped = false;
            real = null;
            Guard.fail(Feature.RENDER_SCALE, t);
        }
    }

    /** Gives the scaled target's memory back while the world renders at full size. */
    private static void release() {
        AntiAlias.free();
        try {
            world.destroyBuffers();
        } catch (Throwable t) {
            Log.warn("Render scale: could not free the scaled world target: " + t);
        }
        world = null;
    }

    private static void ensure(RenderTarget main, int sw, int sh) {
        if (world != null && world.width == sw && world.height == sh && world.antimatter$isStencilEnabled() == main.antimatter$isStencilEnabled()) {
            return;
        }
        // RenderTarget's resize (also run on creation) turns the depth test on; the level starts from the state it had
        boolean depthTest = GL11C.glIsEnabled(GL11C.GL_DEPTH_TEST);
        try {
            allocate(main, sw, sh);
        } finally {
            if (depthTest) RenderSystem.enableDepthTest();
            else RenderSystem.disableDepthTest();
        }
    }

    private static void allocate(RenderTarget main, int sw, int sh) {
        boolean stencil = main.antimatter$isStencilEnabled();
        if (world != null && world.antimatter$isStencilEnabled() && !stencil) {
            // A mod turned stencil on for what it took to be the main target during a level frame: give the real main
            // target the stencil it asked for (as without the scale) instead of dropping it again every frame.
            main.antimatter$enableStencil();
            stencil = main.antimatter$isStencilEnabled();
            if (!stencil) {
                world.destroyBuffers();
                world = null;
            }
        }
        if (world == null) {
            world = new TextureTarget(sw, sh, true, Minecraft.ON_OSX);
            world.setClearColor(0f, 0f, 0f, 0f);
            checkCopy = true;
        } else if (world.width != sw || world.height != sh) {
            world.resize(sw, sh, Minecraft.ON_OSX);
            checkCopy = true;
        }
        if (stencil && !world.antimatter$isStencilEnabled()) {
            world.antimatter$enableStencil();
            checkCopy = true;
        }
    }

    /**
     * GameRenderer.renderLevel at the hand (and at its end; also first thing in the display-rate camera's split): copy
     * the scaled world onto the real main target and bind it with its full viewport. Does nothing when not swapped.
     */
    public static void finishLevel() {
        finishLevel(false);
    }

    /**
     * The depth blit is dead when vanilla's hand clear follows at once: GameRenderer.renderLevel calls
     * {@code RenderSystem.clear(256)} right after the {@code hand} popPush when renderHand is set, on the main target this
     * method binds. That clear covers the whole target (scissor off) and writes depth (depth mask on), so no depth value
     * of the blit survives or is read in between. Stencil is not cleared by it and is still copied.
     */
    static boolean depthDead(boolean handClearNext, boolean scissor, boolean depthMask, boolean nothingElseHooked) {
        return handClearNext && !scissor && depthMask && nothingElseHooked;
    }

    /**
     * No other mod hooks renderLevel or the clear itself, no frame splitting or capture hooks a clear, no unknown world
     * stage listener. The shader add-on counts here: with a pack its hook leaves the hand's depth clear out.
     */
    private static boolean handPathOwned() {
        if (handOwned == null) {
            handOwned = rip.antimatter.core.ForeignPatches.hits("net.minecraft.client.renderer.GameRenderer", java.util.Set.of("renderLevel"), true).isEmpty()
                    && rip.antimatter.core.ForeignPatches.hits("com.mojang.blaze3d.systems.RenderSystem", java.util.Set.of("clear"), true).isEmpty()
                    && rip.antimatter.core.ForeignPatches.hits("com.mojang.blaze3d.platform.GlStateManager", java.util.Set.of("_clear"), true).isEmpty();
            handStages = rip.antimatter.boot.BusListeners.standardWorldStages();
        }
        return handOwned && handStages != null && handStages.unchanged()
                && rip.antimatter.drc.Drc.idle() && !rip.antimatter.drc.Layering.live;
    }

    /** @param handClearNext the caller is the {@code hand} point of renderLevel and renderHand is set */
    public static void finishLevel(boolean handClearNext) {
        if (!swapped) return;
        swapped = false;
        RenderTarget main = real;
        real = null;
        TextureTarget w = world;
        inOwn = true;
        try {
            boolean check = checkCopy;
            if (check) {
                while (GL11C.glGetError() != GL11C.GL_NO_ERROR) {
                    // earlier errors are not this copy's
                }
            }
            boolean timed = SpanSampling.due(copies);
            if (timed) SPAN.begin();
            // A direct frame's main target is the window (framebuffer 0): the copy below goes straight into it. The copy
            // reads only the scaled target, so no copy-on-read rule of direct present fires for it.
            boolean direct = rip.antimatter.present.DirectPresent.active && main.frameBufferId == 0;
            // The binds come first: Antimatter's draw batching flushes queued world draws on a framebuffer change, and
            // those must still see the scaled target with the scissor state they were queued under.
            GlStateManager._glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, w.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, main.frameBufferId);
            // Upscale sharpening draws the color as a pass that sets and restores its own state (bindings included);
            // otherwise, or when it cannot, the linear blit below copies it.
            // The pass samples the scaled color with linear filtering: set it through vanilla so its cached filter mode
            // matches GL (a no-op after the first frame; a resize puts nearest back and this sets linear again).
            if (Sharpen.wanted(w.width, w.height, main.width, main.height)) w.setFilterMode(GL11C.GL_LINEAR);
            boolean sharpened = AntiAlias.finish(w, main) || Sharpen.upscale(w.getColorTextureId(), w.width, w.height, w.width, w.height, main);
            // glBlitFramebuffer obeys the scissor test; raw calls keep GlStateManager's cache as it was
            boolean scissor, depthMask;
            // vanilla's cache, no GL query; off unconditionally (one call, no wait) so GL is off whatever a raw
            // enable left behind, and back on below only where the cache has it on: GL then agrees with the cache
            GlStateManager._backupGlState(CACHE);
            scissor = CACHE.scissorEnabled;
            depthMask = CACHE.depthMask;
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            cachedReads++;
            if (!sharpened) {
                GlStateManager._glBlitFrameBuffer(0, 0, w.width, w.height, 0, 0, main.width, main.height,
                        GL11C.GL_COLOR_BUFFER_BIT, GL11C.GL_LINEAR);
            }
            // Depth (and stencil) copy only between matching formats: a stencil a mod turned on during this frame on
            // the scaled target alone is matched at the next frame's start.
            boolean depthCovered = false;
            if (main.antimatter$isStencilEnabled() == w.antimatter$isStencilEnabled()) {
                boolean dead = handClearNext
                        && depthDead(handClearNext, scissor, depthMask, handPathOwned());
                int bits = (dead ? 0 : GL11C.GL_DEPTH_BUFFER_BIT) | (w.antimatter$isStencilEnabled() ? GL11C.GL_STENCIL_BUFFER_BIT : 0);
                if (dead) deadDepth++;
                if (bits != 0) {
                    GlStateManager._glBlitFrameBuffer(0, 0, w.width, w.height, 0, 0, main.width, main.height, bits, GL11C.GL_NEAREST);
                }
                depthCovered = true; // copied, or the hand's full depth clear comes next
            }
            if (timed) SPAN.end();
            if (scissor) GL11C.glEnable(GL11C.GL_SCISSOR_TEST);
            main.bindWrite(true);
            if (direct && depthCovered && rip.antimatter.present.DirectPresent.active) {
                // every color pixel of the window is written above, and depth too or the hand's clear comes next.
                // Without the depth the window would keep the last frame's depth where the main target keeps its own:
                // no cover then, and direct present turns itself off at the frame's end (its vanilla path is exact).
                rip.antimatter.present.DirectPresent.onScaledCover();
                directCovers++;
            }
            copies++;
            if (check) {
                checkCopy = false;
                int err = GL11C.glGetError();
                if (err != GL11C.GL_NO_ERROR) {
                    Guard.disable(Feature.RENDER_SCALE, String.format(Locale.ROOT,
                            "the scaled world could not be copied to the main target (GL error 0x%04X)", err));
                }
            }
        } catch (Throwable t) {
            Guard.fail(Feature.RENDER_SCALE, t);
            try {
                main.bindWrite(true);
            } catch (Throwable ignored) {
            }
        } finally {
            inOwn = false;
        }
        if (frameForeign) {
            if (++foreignFrames >= FOREIGN_FRAMES) {
                Guard.disable(Feature.RENDER_SCALE, foreignWhy);
            }
        } else {
            foreignFrames = 0;
        }
    }

    /** Minecraft.runTick HEAD: a level render that threw while swapped leaves the getter on the scaled target. */
    public static void abort() {
        if (!swapped) return;
        swapped = false;
        real = null;
        Log.warn("Render scale: the last level frame did not finish, the main target is restored without a copy");
    }

    /** The getter's answer while swapped (render thread only). */
    public static RenderTarget target(RenderTarget main) {
        TextureTarget w = world;
        return swapped && w != null && RenderSystem.isOnRenderThread() ? w : main;
    }

    // ---------------------------------------------------------------- viewport rule and safety nets

    /**
     * RenderTarget._bindWrite RETURN while swapped. A bind without a viewport keeps vanilla's assumption that the
     * viewport is the target's size: the scaled target gets its own size, a window sized target (entity outlines) gets
     * the full size.
     */
    public static void bound(RenderTarget target, boolean setViewport) {
        if (!swapped || setViewport) return;
        TextureTarget w = world;
        RenderTarget r = real;
        if (target == w) {
            GlStateManager._viewport(0, 0, w.viewWidth, w.viewHeight);
        } else if (r != null && target.width == r.width && target.height == r.height) {
            GlStateManager._viewport(0, 0, target.viewWidth, target.viewHeight);
        }
    }

    /** GlStateManager._viewport HEAD while swapped: a viewport larger than the scaled target while it is bound. */
    public static void onViewport(int width, int height) {
        if (!swapped) return;
        if (inOwn || frameForeign) return;
        TextureTarget w = world;
        if (w == null || width <= w.width && height <= w.height) return;
        if (GlGuest.vanillaDrawFramebuffer() != w.frameBufferId) return;
        Caller from = caller();
        if (from.own) {
            // Antimatter's own code, which rebinds or restores before it draws: named once, never a reason to stop
            ownOnce("a " + width + "x" + height + " viewport on the scaled world target", from);
            return;
        }
        foreign("a " + width + "x" + height + " viewport on the scaled world target from " + from.text);
    }

    /** GlStateManager._glBindFramebuffer HEAD while swapped: a bind of the real main target by a cached reference. */
    public static void onBind(int target, int framebuffer) {
        if (!swapped) return;
        RenderTarget r = real;
        if (inOwn || frameForeign || r == null) return;
        // A direct present frame points the real main target at the window (framebuffer 0): a bind through the real
        // main object is then a bind of 0, told apart from a plain window bind by direct present's main bind flag.
        boolean realBind = framebuffer != 0 ? framebuffer == r.frameBufferId
                : r.frameBufferId == 0 && rip.antimatter.present.DirectPresent.mainBinding;
        if (!realBind) return;
        if (target != GL30C.GL_FRAMEBUFFER && target != GL30C.GL_DRAW_FRAMEBUFFER) return;
        Caller from = caller();
        if (from.own) {
            ownOnce("a bind of the full size main target", from);
            return;
        }
        foreign("a bind of the full size main target from " + from.text);
    }

    private static void foreign(String why) {
        frameForeign = true;
        foreignWhy = why;
        if (foreignFrames == 0) Log.info("Render scale: " + why);
    }

    // ---------------------------------------------------------------- caller stacks (only walked when a net trips)

    private static final int STACK_FRAMES = 5;
    private static final java.util.Set<String> ownSeen = new java.util.HashSet<>();

    /** The stack outside the GL wrappers; {@code own} when its first frame is Antimatter (its mixin handlers included). */
    private record Caller(boolean own, String text) {
    }

    private static Caller caller() {
        List<StackWalker.StackFrame> st = stack();
        if (st.isEmpty()) return new Caller(false, "an unknown caller");
        boolean own = false;
        for (StackWalker.StackFrame f : st) {
            if (f.getClassName().startsWith("com.mojang.blaze3d.")) continue; // RenderTarget and other wrappers
            own = f.getClassName().matches("rip\\.antimatter\\.(?!shaders\\.).*") || f.getMethodName().contains("$antimatter$");
            break;
        }
        return new Caller(own, stackText(st.subList(0, Math.min(STACK_FRAMES, st.size()))));
    }

    /** The stack below GlStateManager and RenderSystem (Antimatter's scale code and the JDK left out). */
    private static List<StackWalker.StackFrame> stack() {
        return StackWalker.getInstance().walk(s -> s
                .filter(f -> {
                    String n = f.getClassName();
                    return !n.equals("com.mojang.blaze3d.platform.GlStateManager") && !n.equals("com.mojang.blaze3d.systems.RenderSystem")
                            && !n.startsWith("rip.antimatter.scale.") && !n.startsWith("java.") && !n.startsWith("jdk.");
                })
                .toList());
    }

    private static String stackText(List<StackWalker.StackFrame> frames) {
        StringBuilder b = new StringBuilder();
        for (StackWalker.StackFrame f : frames) {
            if (b.length() > 0) b.append(" < ");
            String c = f.getClassName();
            b.append(c.substring(c.lastIndexOf('.') + 1)).append('.').append(f.getMethodName()).append(':')
                    .append(f.getLineNumber());
        }
        return b.toString();
    }

    private static void ownOnce(String what, Caller from) {
        if (ownSeen.size() < 32 && ownSeen.add(what + from.text)) {
            Log.info("Render scale: ignored " + what + " from Antimatter's own " + from.text);
        }
    }

    // ---------------------------------------------------------------- status

    private static int lastSw, lastSh, lastW, lastH;

    /** Rebuilds the status line only when something in it changed; logs once per change of scale, source or reason. */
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
        if (why == null) {
            status = String.format(Locale.ROOT, "Render scale: %s %d%% (%s; %dx%d of %dx%d)", src, percent, reason, sw, sh, w, h);
        } else if ("100%".equals(why)) {
            status = "Render scale: " + src + ("auto".equals(src) && adaptiveOnDevice() ? " 100%" : " off") + " (" + reason + ")";
        } else {
            status = "Render scale: " + src + " " + percent + "% inactive (" + why + ")";
        }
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
        out.add(String.format(Locale.ROOT, "Auto on this device: plain %d%%, shader packs %d%% (%s)", auto(false), auto(true),
                autoReason(false)));
        if (adaptiveOnDevice()) {
            out.add(String.format(Locale.ROOT, "Adaptive Auto: %d%%%s, GPU median %.2f ms over %d samples, lowers above %.2f ms, returns below %.2f ms"
                            + " estimated at full resolution, %d changes, cooldown %d s", ADAPT.percent(), adaptiveInUse() ? "" : " (not in use)",
                    ADAPT.medianMs(), ADAPT.samples(), ADAPTIVE_MS, AdaptiveScale.RETURN_FRACTION * ADAPTIVE_MS, PLAIN_DRIVER.switches,
                    ADAPT.cooldownNs() / AdaptiveScale.SECOND));
        }
        if (packAdaptiveOnDevice()) {
            double r = PACK_ADAPT.ratio();
            out.add(String.format(Locale.ROOT, "Adaptive Auto, shader packs: %d%% (between %d%% and %d%%)%s, GPU median %.2f ms over %d samples,"
                            + " lowers above %.2f ms, returns below %.2f ms estimated at %d%% (%s), %d changes (%d for no gain), cooldown %d s",
                    auto(true), packBase(), packFloor(), packAdaptiveInUse() ? "" : " (not in use)", PACK_ADAPT.medianMs(), PACK_ADAPT.samples(),
                    PACK_ADAPTIVE_MS, AdaptiveScale.RETURN_FRACTION * PACK_ADAPTIVE_MS, packBase(),
                    Double.isNaN(r) ? "pixel ratio until measured" : String.format(Locale.ROOT, "measured ratio %.2f", r),
                    PACK_DRIVER.switches, PACK_ADAPT.noGainReturns(), PACK_ADAPT.cooldownNs() / AdaptiveScale.SECOND));
        } else if (packFloor() >= 50 && table(false) < 100) {
            out.add("Adaptive Auto, shader packs: inactive, the shader add-on does not render below " + packFloor() + "%");
        }
        out.add("Setting: " + (Feature.RENDER_SCALE.on() ? Config.renderScaleMode : "off")
                + (session > 0 ? ", Benchmark session " + session + "%" : ""));
        if (copies > 0) {
            String gpu = SPAN.samples() > 0 ? String.format(Locale.ROOT, "%.3f ms GPU over %d timed frames", SPAN.avgNs() / 1e6, SPAN.samples())
                    : (SpanSampling.armed() ? "GPU time is being measured" : "GPU time is measured from now on");
            out.add(String.format(Locale.ROOT, "Upscale copy: %s, %d frames, %d dead depth copies left out%s, %d cached state reads%s%s",
                    gpu, copies, deadDepth, "", cachedReads, "",
                    directCovers > 0 ? ", " + directCovers + " direct scaled frames" : ""));
        }
        SpanSampling.arm();
        out.add(Sharpen.line());
        out.add(AntiAlias.line());
        return out;
    }

    // ---------------------------------------------------------------- Benchmark measurements

    /** A measured percent for this renderer (0: none). */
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
        p.setProperty(key + ".driver", String.valueOf(Machine.glVersion));
        try {
            var win = Minecraft.getInstance().getWindow();
            p.setProperty(key + ".window", win.getWidth() + "x" + win.getHeight());
        } catch (Throwable ignored) {
        }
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
        return Math.max(50, Math.min(100, p));
    }

    private static boolean isLoaded(String mod) {
        try {
            return net.neoforged.fml.ModList.get() != null && net.neoforged.fml.ModList.get().isLoaded(mod);
        } catch (Throwable t) {
            return false;
        }
    }
}
