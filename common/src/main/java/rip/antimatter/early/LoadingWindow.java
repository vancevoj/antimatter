package rip.antimatter.early;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Log;
import rip.antimatter.gl.GL;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

/** Paint only on the display owner, between listeners. Never draw into the game's texture atlas. */
public final class LoadingWindow {
    private static boolean live;
    private static int step;
    private static long last;
    private static GlowLoading art;
    private static NavGui canvas;
    private static long begin, end;
    private static boolean fade;

    private LoadingWindow() {}

    public static void bootStep() {
        if (live) return;
        Instant.progress(.25f + .65f * Math.min(1, ++step / 18f));
        if (System.nanoTime() - last < 15_000_000L) return;
        if (Instant.custom() && Display.isCreated()) {
            try {
                if (!Display.isCurrent()) return;
                GameFont.sync();
                int before = OpenGlHelper.isFramebufferEnabled() ? GL11.glGetInteger(36006) : 0;
                if (before != 0) OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, 0);
                try { Instant.pulse(0); }
                finally { if (before != 0) OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, before); }
                last = System.nanoTime();
            } catch (Exception | LinkageError failed) { Instant.log("Loading step: " + failed); }
        }
    }

    public static void game(Minecraft mc) {
        if (live) return;
        live = true;
        if (!Boolean.getBoolean("antimatter.safe")) {
            MenuRoutes.ready(mc);
            if (!Instant.forge()) {
                net.minecraft.client.gui.GuiScreen next = RivalsNotice.before(mc.currentScreen, false);
                if (next != mc.currentScreen) mc.displayGuiScreen(next);
            }
            Theme.start(mc, Feature.INSTANT.on());
        }
    }

    public static void begin() {
        CreativeWarmup.clear();
        if (!live || Boolean.getBoolean("antimatter.safe") || "minecraft".equals(Config.text("loading.screen", "antimatter"))) return;
        step = 0;
        fade = GameOptions.flag("ui.loadingFade", false);
        art = new GlowLoading();
        if (canvas == null) canvas = NavGui.create(new VanillaTitle());
        begin = System.nanoTime();
        end = 0;
        paint(0, true);
    }

    public static void next() {
        if (art == null || end != 0) return;
        ++step;
        if (System.nanoTime() - last >= 12_000_000L) paint(1f - 4f / (step + 4), true);
    }

    public static void finish() {
        if (art == null) return;
        paint(1, true);
        if (fade) end = System.nanoTime();
        else clear();
    }

    public static void frame() {
        if (end != 0 && art != null) {
            if (System.nanoTime() - end < 500_000_000L) paint(1, false);
            else clear();
        }
    }

    private static void clear() {
        if (canvas != null) canvas.delete();
        canvas = null;
        art = null;
        end = 0;
    }

    private static void paint(float progress, boolean swap) {
        try {
            if (!Display.isCreated() || !Display.isCurrent()) return;
            int w = Display.getWidth(), h = Display.getHeight();
            if (w <= 0 || h <= 0) return;
            GameFont.sync();
            int before = OpenGlHelper.isFramebufferEnabled() ? GL11.glGetInteger(36006) : 0;
            if (before != 0) OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, 0);
            try {
                long now = System.nanoTime();
                float alpha = end != 0 ? 1 - Old.clamp((now - end) / 500_000_000f, 0, 1)
                        : fade ? Old.clamp((now - begin) / 500_000_000f, 0, 1) : 1;
                int scale = 1;
                while (w / (scale + 1) >= 320 && h / (scale + 1) >= 240) ++scale;
                canvas.begin(0, w, h, scale, true);
                try {
                    canvas.fill(0, 0, w, h, Math.round(alpha * 255) << 24);
                    art.draw(canvas, (float) w / scale, (float) h / scale, progress, alpha, false);
                } finally {
                    canvas.end();
                    // The canvas exits in modelview, but the cached driver mode may still be projection.
                    if (Feature.GL.on()) GL.afterSplash();
                }
                if (swap) Display.update();
                last = now;
            } finally {
                if (before != 0) OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, before);
            }
        } catch (Exception | LinkageError error) {
            clear();
            Log.warn("Resource loading picture unavailable: " + error);
        }
    }
}
