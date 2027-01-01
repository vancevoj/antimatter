package ee.vance.antimatter.frame;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.boot.BusListeners;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.events.FastBus;
import ee.vance.antimatter.gpu.gl.GlGuest;
import ee.vance.antimatter.present.DirectPresent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.neoforge.client.GlStateBackup;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

/**
 * {@code frame.windowClear} (T1): at the start of every frame vanilla clears colour and depth of whatever framebuffer is
 * bound, which after the last frame's present is the window. The window's colour is then written in full by the final
 * blit of the main target (a full-viewport quad that writes red, green and blue of every pixel and normally masks alpha) before
 * anything shows it, so clearing it is a full-screen write that changes nothing anyone sees; on integrated GPUs whose
 * window buffers have no fast clear it is a real one. The last copy disables depth testing and depth
 * writes, so its window depth is unused. Keep all depth clears of the world target. Only while the window is bound (by
 * GlStateManager, no raw binds by mods), the final blit is vanilla's (no other mod patches it) and none of Antimatter's own
 * window paths (direct present, display-rate camera, frame generation) runs. The window's alpha channel, which a desktop
 * compositor does not show for an opaque window, can also be overwritten by the final copy.
 */
public final class WindowClear {
    private static boolean prepared;
    private static boolean usable;
    private static long skipped;
    private static long kept, untouched;
    private static boolean finalCopyOnly;

    private static boolean whole, opaque;
    private static long lastWindow, wholeWrites;

    /** Only the main target going to an opaque window can overwrite all
     * four channels without preserving the destination alpha. */
    public static boolean wholePixel(RenderTarget source) {
        if (!whole) return false;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (source != mc.getMainRenderTarget() || GlGuest.vanillaDrawFramebuffer() != 0)
                return false;
            whole = false;
            long window = mc.getWindow().getWindow();
            if (window == 0) return false;
            if (window != lastWindow) {
                opaque = GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_TRANSPARENT_FRAMEBUFFER) == GLFW.GLFW_FALSE;
                lastWindow = window;
            }
            if (opaque) wholeWrites++;
            return opaque;
        } catch (Throwable failure) {
            blank = -1;
            whole = false;
            Guard.fail(Feature.WINDOW_CLEAR, failure);
            return false;
        }
    }

    private static int blank = -1, clean = -1;
    private static boolean confirmed, previous;
    private static long retained;
    private static float[] channels;
    private static final float[] saved = new float[4];
    private static boolean sawBind;
    private static long omitted;
    private static ShaderInstance checked;
    private static FastBus.Registrations stages;
    private static final GlStateBackup state = new GlStateBackup();

    /** A full alpha clear makes the outline overlay transparent. A later
     * bind (including outline processing or a custom draw) voids the proof. */
    public static void cleared(RenderTarget target, float[] color) {
        if (!whole || !sawBind || target.frameBufferId <= 0 || color[3] != 0) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.levelRenderer == null || target != mc.levelRenderer.entityTarget()) return;
            RenderSystem.backupGlState(state);
            if (!state.scissorEnabled && state.colorMaskAlpha) {
                blank = target.frameBufferId;
                if (state.colorMaskRed && state.colorMaskGreen && state.colorMaskBlue
                        && (!target.useDepth || state.depthMask) && !target.antimatter$isStencilEnabled()) {
                    clean = blank;
                    channels = color;
                    System.arraycopy(color, 0, saved, 0, 4);
                }
            }
        } catch (Throwable failure) {
            blank = -1;
            whole = false;
            Guard.fail(Feature.WINDOW_CLEAR, failure);
        }
    }

    public static void bound(int framebuffer) {
        sawBind = true;
        if (framebuffer == blank) blank = -1;
        if (framebuffer == clean) clean = -1;
    }

    /** LevelRenderer immediately rebinds the main target. Leave it bound
     * while repeating the state of a clear whose contents are still there. */
    public static boolean retainOutline(RenderTarget target) {
        if (!previous || !whole || !sawBind || clean <= 0 || clean != target.frameBufferId) return false;
        previous = false;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (target != mc.levelRenderer.entityTarget() || checked != mc.gameRenderer.blitShader
                    || stages == null || !stages.unchanged() || !java.util.Arrays.equals(saved, channels)
                    || GlGuest.vanillaDrawFramebuffer() != mc.getMainRenderTarget().frameBufferId) return false;
            if (ee.vance.antimatter.scale.RenderScale.swapped) {
                // The scaled world target stays bound: vanilla's next bindWrite(false) gives it its own viewport, so a
                // window sized one here would only cover more than the bound target for that one call.
                RenderTarget bound = mc.getMainRenderTarget();
                RenderSystem.viewport(0, 0, bound.viewWidth, bound.viewHeight);
            } else {
                RenderSystem.viewport(0, 0, target.viewWidth, target.viewHeight);
            }
            RenderSystem.clearColor(saved[0], saved[1], saved[2], saved[3]);
            if (target.useDepth) RenderSystem.clearDepth(1.0);
            blank = clean;
            retained++;
            return true;
        } catch (Throwable failure) {
            clean = blank = -1;
            whole = false;
            Guard.fail(Feature.WINDOW_CLEAR, failure);
            return false;
        }
    }

    public static boolean emptyOutline(RenderTarget target) {
        if (!whole || blank <= 0 || blank != target.frameBufferId) return false;
        try {
            blank = -1;
            Minecraft mc = Minecraft.getInstance();
            if (GlGuest.vanillaDrawFramebuffer() != mc.getMainRenderTarget().frameBufferId) return false;
            ShaderInstance shader = mc.gameRenderer.blitShader;
            if (shader == null) return false;
            if (checked != shader) {
                checked = shader;
                stages = null;
                String owner = "net.minecraft.client.renderer.LevelRenderer";
                if (shader.getClass() == ShaderInstance.class && DirectPresent.vanillaBlitShader(mc)
                        && ForeignPatches.touching(owner, "doEntityOutline") == null
                        && ForeignPatches.touching("com.mojang.blaze3d.pipeline.RenderTarget", "clear") == null) {
                    stages = BusListeners.standardWorldStages();
                }
            }
            if (stages == null || !stages.unchanged()) return false;
            confirmed = clean == target.frameBufferId;
            omitted++;
            return true;
        } catch (Throwable failure) {
            blank = -1;
            whole = false;
            Guard.fail(Feature.WINDOW_CLEAR, failure);
            return false;
        }
    }

    private WindowClear() {
    }

    /** The mask for vanilla's frame-start clear. */
    public static int mask(int mask) {
        blank = -1;
        previous = confirmed;
        confirmed = false;
        sawBind = whole = false;
        if ((mask & 0x4000) == 0 || !Feature.WINDOW_CLEAR.on() || WindowReturn.fullFrame()) {
            return mask;
        }
        if (!prepared) {
            prepared = true;
            String foreign = ForeignPatches.touching("com/mojang/blaze3d/pipeline/RenderTarget", "blitToScreen");
            String foreign2 = ForeignPatches.touching("com/mojang/blaze3d/pipeline/RenderTarget", "_blitToScreen");
            if (foreign != null || foreign2 != null) {
                Guard.disable(Feature.WINDOW_CLEAR, "other mods patch the final blit: " + (foreign != null ? foreign : foreign2));
                return mask;
            }
            finalCopyOnly = ForeignPatches.touching("net.minecraft.client.Minecraft", "runTick") == null;
            usable = true;
        }
        if (!usable || GlGuest.vanillaDrawFramebuffer() != 0 || Feature.PRESENT_DIRECT.on()
                || Feature.DRC_LATCH.on() || Feature.DRC_POINTS.on() || Feature.FRAMEGEN.on() || ee.vance.antimatter.fg.FgPresenter.running()) {
            kept++;
            return mask;
        }
        skipped++;
        if (finalCopyOnly && mask == 0x4100 && !ee.vance.antimatter.api.ShaderBridge.packActive()) {
            whole = true;
            untouched++;
            return 0;
        }
        return mask & ~0x4000;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "window clear %s: colour clear left out %d frames, kept %d, depth omitted %d, whole writes %d, empty outlines %d, retained %d", Feature.WINDOW_CLEAR.on() ? "on" : "off", skipped, kept, untouched, wholeWrites, omitted, retained);
    }
}
