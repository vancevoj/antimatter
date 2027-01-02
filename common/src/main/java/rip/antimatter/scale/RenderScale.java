package rip.antimatter.scale;

import rip.antimatter.bench.Bench;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.early.HardwareDefaults;
import rip.antimatter.gl.GL;
import rip.antimatter.shading.Shaders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GLContext;

/** World target only. Always restore the game's dimensions and framebuffer before the hand. */
public final class RenderScale {
    private static Framebuffer source;
    private static boolean drawing, packed;
    private static long revision = -1, frames;
    private static int width, height, percent = 100;
    private static float strength;
    private static String packName;

    private RenderScale() {}

    public static Framebuffer target() { return drawing ? source : null; }
    public static int percent() { return percent; }

    private static int amount(String mode, int auto) {
        if ("auto".equals(mode)) return auto;
        try { return Math.max(25, Math.min(100, Integer.parseInt(mode))); }
        catch (NumberFormatException unknown) { return 100; }
    }

    private static void settings(Minecraft mc) {
        boolean pack = Shaders.enabled() != null;
        if (revision == Config.revision() && pack == packed && width == mc.displayWidth && height == mc.displayHeight
                && (!pack || Shaders.name().equals(packName))) return;
        revision = Config.revision();
        packed = pack;
        packName = pack ? Shaders.name() : null;
        width = mc.displayWidth;
        height = mc.displayHeight;
        HardwareDefaults device = HardwareDefaults.preview();
        String mode = Config.text(HardwareDefaults.SCALE_MODE_KEY, "auto");
        percent = Feature.RENDER_SCALE.on() ? amount(mode, pack ? device.packScale() : device.worldScale()) : 100;
        if (pack && HardwareDefaults.fastFits(HardwareDefaults.previewKind())) {
            String speed = Config.text(HardwareDefaults.FAST_KEY, "auto");
            percent = Math.min(percent, amount(speed, width * (long) height >= 3840L * 2160 ? 67 : 100));
        }
        String sharp = Config.text(HardwareDefaults.SHARPEN_KEY, "auto");
        strength = "off".equals(sharp) ? 0 : amount(sharp, 50) * .01f;
    }

    public static void begin(Minecraft mc, float partial) {
        if (mc.theWorld == null || mc.thePlayer == null || mc.gameSettings.anaglyph || mc.entityRenderer.isShaderActive()
                || !OpenGlHelper.isFramebufferEnabled() || !GLContext.getCapabilities().OpenGL20
                || Boolean.getBoolean("antimatter.safe") || Bench.inTrial()) return;
        settings(mc);
        if (width < 64 || height < 64) return;
        int w = Math.max(1, (width * percent + 50) / 100), h = Math.max(1, (height * percent + 50) / 100);
        if (!FrameGen.begin(mc, w, h) && percent >= 100) return;
        try {
            if (Feature.GL.on()) GL.sync();
            Resample.init();
            if (source == null || source.framebufferWidth != w || source.framebufferHeight != h) {
                if (source != null) source.deleteFramebuffer();
                source = new Framebuffer(w, h, true);
                source.setFramebufferFilter(GL11.GL_LINEAR);
                // A raw shader draw bypasses the deferred texture filters in the game renderer.
                // Make the single level complete now, including when the driver reuses a texture name.
                if (Feature.GL.on()) GL.sync();
                int old = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, source.framebufferTexture);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL, 0);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, old);
            }
            source.bindFramebuffer(true);
            mc.displayWidth = w;
            mc.displayHeight = h;
            drawing = true;
        } catch (RuntimeException | LinkageError error) {
            Guard.fail(Feature.RENDER_SCALE, "world target", error);
            close();
            mc.getFramebuffer().bindFramebuffer(true);
        }
    }

    public static void finish() {
        if (!drawing) return;
        Minecraft mc = Minecraft.getMinecraft();
        drawing = false;
        mc.displayWidth = width;
        mc.displayHeight = height;
        if (Feature.GL.on()) GL.sync();
        Framebuffer result = FrameGen.capture(source);
        mc.getFramebuffer().bindFramebuffer(true);
        try {
            present(result);
            frames++;
        } catch (RuntimeException | LinkageError error) {
            source.framebufferRender(width, height);
            Guard.fail(Feature.RENDER_SCALE, "upscale", error);
            close();
        }
    }

    static void present(Framebuffer image) {
        Resample.draw(image, width, height, percent < 100 ? strength : 0);
        if (Feature.DRC_POINTS.on()) PresentPoint.world(width, height);
    }

    public static void close() {
        if (drawing) finish();
        if (source != null) source.deleteFramebuffer();
        source = null;
        revision = -1;
        FrameGen.close();
        Resample.close();
    }
}
