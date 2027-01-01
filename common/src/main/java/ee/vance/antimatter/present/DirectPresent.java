package ee.vance.antimatter.present;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.gpu.CommandEncoder;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.GpuDevice;
import ee.vance.antimatter.gpu.TargetFormat;
import ee.vance.antimatter.mixin.present.RenderTargetAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import org.lwjgl.opengl.GL30C;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * S4a, direct back-buffer frames. Vanilla renders every frame into the main framebuffer object and then copies it
 * to the window with a full-screen blit: at 1080p that is 8 MB read plus 8 MB written per frame, pure bandwidth,
 * which is what an integrated GPU has least of. When nothing samples the main target this frame, Antimatter points
 * the main target at the window's own back buffer (framebuffer 0) and skips the blit.
 *
 * <p>Exactness, by construction and by runtime proof:
 * <ul>
 *   <li>Gate: the window's back buffer must have the same color and depth formats as the main target (queried, then
 *       proven with a 1 pixel test blit), no multisampling, the same size, and the blit shader must be vanilla's (a
 *       resource pack could change it). The blit is a 1:1 nearest copy of RGB, so skipping it changes no pixel.</li>
 *   <li>Only frames that render the level go direct: the level renderer clears the whole target first, so nothing
 *       from the previous frame is visible either way.</li>
 *   <li>Copy-on-read: any read of the main target during a direct frame (texture id, bindRead, blit, depth copy, a
 *       bind of the real framebuffer id) first blits the back buffer into the main target, then the rest of the
 *       frame runs on the vanilla path, and the next frames too (with backoff).</li>
 *   <li>A draw to the window while vanilla would be drawing to the (later overwritten) window, not the main target,
 *       triggers the same copy, so that draw stays invisible like in vanilla.</li>
 *   <li>Screenshots taken between frames (F2) wait for the next frame, which runs on the vanilla path.</li>
 *   <li>A read between frames that cannot be served (the back buffer is gone after the swap) turns the feature off
 *       for the session and names the reader in the log.</li>
 * </ul>
 * Render thread only.
 *
 * <p>GPU access goes through the GPU layer (window target, copies, target formats, the proof's pipelines, timers).
 * The feature itself is GL only: renderpearl on 26.x never exposes the swapchain image as a render target, so there is
 * nothing to point the main target at.
 */
public final class DirectPresent {
    public static final int BIND_MAIN = 0;
    public static final int BIND_SCREEN = 1;
    public static final int BIND_OTHER = 2;

    // Live state, read by hot hooks.
    public static boolean active;
    public static int bind = BIND_OTHER;
    public static boolean mainBinding;
    public static boolean quiet;

    private static RenderTarget main;
    private static int realFbo = -1;
    private static boolean pendingCopy;
    private static boolean fb0Valid;
    private static boolean mainStale;
    private static boolean levelCleared;
    private static boolean inFrame;
    private static boolean levelFrame;
    private static boolean clearHookAlive;
    private static int levelFramesWithoutHook;
    private static boolean screenshotHookChecked;

    // Decision.
    private static int cooldown;
    private static int backoff = 30;
    private static int cleanStreak;
    private static boolean sticky;
    private static String stickyWhy = "";
    private static final List<Runnable> DEFERRED = new ArrayList<>();

    // Gate.
    private static int gateW = -1;
    private static int gateH = -1;
    private static int gateFbo = -1;
    private static Object gateShader;
    private static boolean gateOk;
    private static String gateWhy = "not checked yet";
    /** Depth (and stencil) aspects the copy-on-read moves along with color. */
    private static int copyAspects;
    /** The main target as the GPU layer sees it (reads the vanilla object's current framebuffer). */
    private static ee.vance.antimatter.gpu.RenderTarget mainGpu;
    private static RenderTarget mainGpuOf;

    private static String proofNote = "";

    // Stats.
    private static long directFrames;
    private static long fboFrames;
    private static long copies;
    private static long staleReads;
    private static long deferredGrabs;
    private static long scaledCovers;
    private static String lastFallback = "none";
    public static final GpuSpan BLIT = new GpuSpan();

    private DirectPresent() {
    }

    // ---------------------------------------------------------------- frame flow

    /** In place of {@code mainRenderTarget.bindWrite(true)} at the start of {@code runTick}'s render part. */
    public static void frameStart(Minecraft mc, RenderTarget target, boolean renderLevel) {
        main = target;
        active = false;
        levelCleared = false;
        inFrame = true;
        levelFrame = renderLevel && mc.level != null && !mc.noRender;
        if (!Feature.PRESENT_DIRECT.on() || ee.vance.antimatter.fg.FgPresenter.running() || ee.vance.antimatter.api.ShaderBridge.packActive()) {
            // (a shader pack reads and writes the main target's color and depth every frame)
            // (frame generation's present thread owns the window: the render thread draws only to its targets)
            fboFrames++;
            return;
        }
        try {
            if (!screenshotHookChecked) {
                // F2 between direct frames relies on the Screenshot.grab wrap (applied late by MixinExtras, and the class
                // loads only on the first screenshot): load it and finish the hook audit before the first direct frame.
                screenshotHookChecked = true;
                net.minecraft.client.Screenshot.class.getName();
                ee.vance.antimatter.core.HookAudit.drain();
                if (!Feature.PRESENT_DIRECT.on()) {
                    fboFrames++;
                    return;
                }
            }
            if (want(mc, renderLevel) && gate(mc, target)) {
                realFbo = target.frameBufferId;
                target.frameBufferId = 0;
                active = true;
                fb0Valid = true;
                pendingCopy = false;
                directFrames++;
                if (++cleanStreak > 2000) {
                    backoff = 30;
                }
            } else {
                fboFrames++;
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    private static boolean want(Minecraft mc, boolean renderLevel) {
        if (ee.vance.antimatter.frame.WindowReturn.fullFrame() || sticky || !DEFERRED.isEmpty()) {
            return false;
        }
        if (cooldown > 0) {
            cooldown--;
            return false;
        }
        if (mc.noRender || !renderLevel || mc.level == null || !mc.isGameLoadFinished()) {
            return false;
        }
        // The display-rate camera reads the frame back (world layer) and presents mid-frame: vanilla path.
        if (ee.vance.antimatter.drc.Drc.wantsFrame()) {
            return false;
        }
        // A scaled world clears and draws its own target; the level clear proof does not hold for the main target.
        if (ee.vance.antimatter.scale.RenderScale.wantsFrame()) {
            return false;
        }
        if (!clearHookAlive) {
            if (++levelFramesWithoutHook == 600) {
                Log.info("Direct present: the level clear was never seen (another mod changed LevelRenderer), staying on the vanilla path");
            }
            return false;
        }
        // Predictable readers of the main target: do not even start.
        if (Minecraft.useShaderTransparency() || mc.gameRenderer.currentEffect() != null) {
            return false;
        }
        return true;
    }

    /** LevelRenderer.renderLevel just cleared the main target (color and depth). */
    public static void onLevelClear() {
        clearHookAlive = true;
        if (active && ee.vance.antimatter.scale.RenderScale.swapped) {
            // the scaled world target's clear, not the window's: the upscale covers the window later (onScaledCover)
            return;
        }
        levelCleared = true;
        if (!active) {
            mainStale = false;
        }
    }

    /**
     * The render scale's upscale has written every color pixel of the window during a direct frame (and its depth, or
     * the hand's full depth clear follows at once): nothing of the previous frame can show, as after the level clear.
     */
    public static void onScaledCover() {
        if (active) {
            levelCleared = true;
            scaledCovers++;
        }
    }

    /**
     * In place of the frame's {@code mainRenderTarget.blitToScreen(w, h)}. Returns true when the blit was skipped
     * (the frame is already in the window).
     */
    public static boolean endFrame(RenderTarget target, int w, int h) {
        if (!active) {
            return false;
        }
        try {
            active = false;
            target.frameBufferId = realFbo;
            pendingCopy = true;
            if (!levelCleared) {
                stick("a direct frame never cleared the main target");
            }
            blitState(target, w, h);
            return true;
        } catch (Throwable t) {
            fail(t);
            return false;
        }
    }

    /** After a vanilla-path blit: the main target is current. Deferred screenshots run now. */
    public static void afterVanillaBlit() {
        mainStale = false;
        pendingCopy = false;
        if (!DEFERRED.isEmpty()) {
            List<Runnable> run = new ArrayList<>(DEFERRED);
            DEFERRED.clear();
            for (Runnable r : run) {
                r.run();
            }
        }
    }

    /** RenderSystem.flipFrame, just before glfwSwapBuffers. */
    public static void beforeSwap() {
        inFrame = false;
        fb0Valid = false;
        if (pendingCopy) {
            pendingCopy = false;
            mainStale = true;
        }
    }

    /** The GL state vanilla's blit leaves behind, without the draw, so the next frame starts identical. */
    private static void blitState(RenderTarget t, int w, int h) {
        GlStateManager._colorMask(true, true, true, false);
        GlStateManager._disableDepthTest();
        GlStateManager._depthMask(false);
        GlStateManager._viewport(0, 0, w, h);
        GlStateManager._disableBlend();
        ShaderInstance s = Minecraft.getInstance().gameRenderer.blitShader;
        if (s != null) {
            s.setSampler("DiffuseSampler", ((RenderTargetAccessor) t).antimatter$colorTexture());
            s.apply();
            s.clear();
        }
        GlStateManager._depthMask(true);
        GlStateManager._colorMask(true, true, true, true);
    }

    // ---------------------------------------------------------------- reads and binds

    public static boolean isMain(RenderTarget t) {
        return t == main;
    }

    /** Someone reads the main target (texture id, bindRead, blit, depth copy). */
    public static void onRead(RenderTarget t, String what) {
        if (t != main || quiet || main == null || !RenderSystem.isOnRenderThread()) {
            return;
        }
        try {
            if (active) {
                fallback(what);
            } else if (pendingCopy && fb0Valid) {
                // Frame done, not yet swapped: the back buffer still holds the image.
                copyFb0(false);
                pendingCopy = false;
                noteFallback(what + " after the frame");
            } else if (mainStale && !levelCleared) {
                staleReads++;
                if (inFrame && levelFrame) {
                    // A level frame read the target before the level cleared it: vanilla would return the last
                    // presented frame, we cannot. Give up the feature for the session.
                    stick(what + " before the level clear, from " + caller());
                } else if (!inFrame) {
                    stick(what + " between frames, from " + caller());
                } else if (staleReads == 1) {
                    // A frame without the level (menus after leaving a world): vanilla screens draw a full
                    // background first, so the older content is not visible. Logged, not fatal.
                    Log.info("Direct present: " + what + " in a frame without the level, after direct frames (from " + caller() + ")");
                }
            }
        } catch (Throwable th) {
            fail(th);
        }
    }

    /** Hook entry for binds: a throw (from the copy-on-read fallback) switches the feature off, never the frame. */
    public static void onBindGuarded(int target, int fb) {
        try {
            onBind(target, fb);
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Hook entry for draws and clears into the window, guarded like {@link #onBindGuarded}. */
    public static void onDrawGuarded() {
        try {
            onDraw();
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** GlStateManager._glBindFramebuffer. */
    public static void onBind(int target, int fb) {
        if (!active || quiet) {
            return;
        }
        if (fb == realFbo && realFbo > 0) {
            // Someone cached the real id and binds it: serve them the real, current main target.
            fallback("bind of the main framebuffer by id from " + caller());
            return;
        }
        if (target == GL30C.GL_FRAMEBUFFER || target == GL30C.GL_DRAW_FRAMEBUFFER) {
            bind = fb == 0 ? (mainBinding ? BIND_MAIN : BIND_SCREEN) : BIND_OTHER;
        }
    }

    /** GlStateManager draw or clear. */
    public static void onDraw() {
        if (active && bind == BIND_SCREEN && !quiet) {
            // Vanilla would draw into the window here, and its blit would cover it. Keep it that way.
            fallback("draw to the window mid-frame");
        }
    }

    /** Main target buffers are about to be destroyed (resize, stencil enable). */
    public static void onDestroy(RenderTarget t) {
        if (t != main || main == null) {
            return;
        }
        if (active) {
            t.frameBufferId = realFbo;
            active = false;
        }
        pendingCopy = false;
        mainStale = false;
        gateFbo = -1;
    }

    /** Screenshot.grab: returns true when it was deferred to the end of the next frame. */
    public static boolean deferGrab(RenderTarget buffer, Runnable grab) {
        if (buffer != main || main == null || !Feature.PRESENT_DIRECT.on() || !RenderSystem.isOnRenderThread()) {
            return false;
        }
        if (active || (pendingCopy && fb0Valid) || !mainStale) {
            return false; // served exactly by copy-on-read, or the main target is current
        }
        DEFERRED.add(grab);
        deferredGrabs++;
        return true;
    }

    private static void fallback(String why) {
        // From here on the main target is the real framebuffer again (the copy and the bind below use it).
        main.frameBufferId = realFbo;
        if (levelCleared) {
            // The window holds this frame so far: move it into the main target and continue there.
            copyFb0(true);
        } else {
            // Before the level clear the window holds only the frame-start clear, and vanilla's main target would
            // still hold the last presented frame. That is exactly what the real target has, unless the last
            // frame was direct too.
            if (mainStale) {
                staleReads++;
                stick(why + " before the level clear, after a direct frame");
            }
            if (bind == BIND_MAIN) {
                quiet = true;
                try {
                    Gpu.device().guest().bind(mainTarget());
                } finally {
                    quiet = false;
                }
            }
        }
        active = false;
        noteFallback(why);
    }

    private static void noteFallback(String why) {
        lastFallback = why;
        cooldown = backoff;
        backoff = Math.min(backoff * 2, 4096);
        cleanStreak = 0;
    }

    /**
     * Back buffer to main target, color and depth. Vanilla's bindings stay as they were, except that "0 meaning main"
     * becomes the real framebuffer when switching to it. The main target must already point at its real framebuffer.
     */
    private static void copyFb0(boolean switchToMain) {
        quiet = true;
        try {
            GpuDevice d = Gpu.device();
            d.encoder().copy(d.windowTarget(), mainTarget(), 0, 0, main.width, main.height,
                    CommandEncoder.ASPECT_COLOR | copyAspects);
            if (switchToMain && bind == BIND_MAIN) {
                d.guest().replaceWindowBinding(mainTarget());
            }
            copies++;
        } finally {
            quiet = false;
        }
    }

    private static ee.vance.antimatter.gpu.RenderTarget mainTarget() {
        if (mainGpuOf != main) {
            mainGpuOf = main;
            mainGpu = Gpu.device().vanillaTarget(main);
        }
        return mainGpu;
    }

    // ---------------------------------------------------------------- gate

    private static boolean gate(Minecraft mc, RenderTarget t) {
        Window w = mc.getWindow();
        ShaderInstance blit = mc.gameRenderer.blitShader;
        if (w.getWidth() != gateW || w.getHeight() != gateH || t.frameBufferId != gateFbo || blit != gateShader) {
            gateW = w.getWidth();
            gateH = w.getHeight();
            gateFbo = t.frameBufferId;
            gateShader = blit;
            String why = check(mc, t, w, blit);
            gateOk = why == null;
            if (!gateOk || !gateWhy.equals("exact")) {
                Log.info("Direct present: " + (gateOk ? "on, window back buffer matches the main target exactly (" + proofNote + ")" : "vanilla path, " + why));
            }
            gateWhy = gateOk ? "exact" : why;
        }
        // sRGB writes would convert on a sRGB-capable back buffer; vanilla never enables it, a mod might.
        return gateOk && !Gpu.device().guest().srgbWrites();
    }

    /** Returns null when the back buffer is provably equivalent to the main target, else the reason. */
    private static String check(Minecraft mc, RenderTarget t, Window w, ShaderInstance blit) {
        if (w.getWidth() < ExactnessProof.SIZE || w.getHeight() < ExactnessProof.SIZE) {
            return "window too small to prove";
        }
        if (t.width != w.getWidth() || t.height != w.getHeight() || t.viewWidth != t.width || t.viewHeight != t.height) {
            return "main target size differs from the window (resolution scaling)";
        }
        if (blit == null || !vanillaBlitShader(mc)) {
            return "a resource pack replaces the blit shader";
        }
        GpuDevice d = Gpu.device();
        quiet = true;
        try {
            TargetFormat m = d.describe(mainTarget());
            TargetFormat s = d.describe(d.windowTarget());
            if (s.samples() != 0) {
                return "the window is multisampled";
            }
            if (m.red() != s.red() || m.green() != s.green() || m.blue() != s.blue() || m.alpha() != s.alpha()
                    || m.colorType() != s.colorType()) {
                return String.format("window color format differs (main %d/%d/%d/%d, window %d/%d/%d/%d)",
                        m.red(), m.green(), m.blue(), m.alpha(), s.red(), s.green(), s.blue(), s.alpha());
            }
            // Encodings may differ only if sRGB writes are off (then both behave linear); checked per frame.
            if (m.depthBits() != s.depthBits() || m.depthType() != s.depthType()) {
                return String.format("window depth format differs (main %d bits type 0x%x, window %d bits type 0x%x)",
                        m.depthBits(), m.depthType(), s.depthBits(), s.depthType());
            }
            if (m.stencilBits() != 0 && m.stencilBits() != s.stencilBits()) {
                return "main target has stencil the window lacks";
            }
            copyAspects = CommandEncoder.ASPECT_DEPTH | (m.stencilBits() != 0 ? CommandEncoder.ASPECT_STENCIL : 0);
            // The proofs run on a scratch target allocated like the main one; the main target is never touched.
            ee.vance.antimatter.gpu.RenderTarget scratch = ExactnessProof.scratch(d, t.width, t.height, m.stencilBits() != 0);
            try {
                if (!d.describe(scratch).sameAttachments(m)) {
                    return "could not allocate a target identical to the main one to prove on";
                }
                // Runtime proof 1: the copy-on-read blit must be legal on this driver.
                d.pollError();
                d.encoder().copy(d.windowTarget(), scratch, 0, 0, 1, 1, CommandEncoder.ASPECT_COLOR | copyAspects);
                int err = d.pollError();
                if (err != 0) {
                    return String.format("the driver refuses the copy-on-read blit (GL error 0x%x)", err);
                }
                // Runtime proof 2: same formats are not enough, the driver must draw identical pixels into both.
                String proof = ExactnessProof.run(d, scratch);
                if (proof != null) {
                    return proof;
                }
                proofNote = "proof passed";
                return null;
            } finally {
                ExactnessProof.free(scratch);
            }
        } finally {
            quiet = false;
        }
    }

    public static boolean vanillaBlitShader(Minecraft mc) {
        for (String f : new String[]{"shaders/core/blit_screen.json", "shaders/core/blit_screen.vsh", "shaders/core/blit_screen.fsh"}) {
            Optional<Resource> r = mc.getResourceManager().getResource(ResourceLocation.withDefaultNamespace(f));
            if (r.isEmpty() || !"vanilla".equals(r.get().sourcePackId())) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- failure and stats

    private static void stick(String why) {
        if (!sticky) {
            sticky = true;
            stickyWhy = why;
            Log.info("Direct present is off for this session: " + why + ". The vanilla path is exact; nothing else changes.");
        }
    }

    private static void fail(Throwable t) {
        if (active && main != null) {
            main.frameBufferId = realFbo;
            active = false;
        }
        Guard.fail(Feature.PRESENT_DIRECT, t);
    }

    private static String caller() {
        StackTraceElement[] st = Thread.currentThread().getStackTrace();
        for (StackTraceElement e : st) {
            String c = e.getClassName();
            if (!c.startsWith("ee.vance.antimatter") && !c.startsWith("java.") && !c.startsWith("com.mojang.blaze3d")
                    && !c.startsWith("jdk.") && !c.startsWith("org.spongepowered") && !c.startsWith("com.llamalad7")) {
                return c + "." + e.getMethodName();
            }
        }
        return "unknown";
    }

    public static String line() {
        if (!Feature.PRESENT_DIRECT.on()) {
            return "Present: vanilla blit" + (Guard.failed(Feature.PRESENT_DIRECT) ? " (feature failed)" : " (off)");
        }
        long total = directFrames + fboFrames;
        String blit = BLIT.samples() > 0 ? String.format(", vanilla blit costs %.2f ms GPU here, saved ~%.0f ms so far",
                BLIT.avgNs() / 1e6, BLIT.avgNs() * directFrames / 1e6) : "";
        String state = sticky ? "off for the session: " + stickyWhy : gateOk ? "direct" : "vanilla path: " + gateWhy;
        return String.format("Present: %s, %d of %d frames direct%s, %d copy-on-read (last: %s), %d screenshots deferred%s",
                state, directFrames, total, scaledCovers > 0 ? " (" + scaledCovers + " of them scaled)" : "", copies,
                lastFallback, deferredGrabs, blit);
    }
}
