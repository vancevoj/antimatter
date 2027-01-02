package rip.antimatter.loop;

import rip.antimatter.core.Feature;
import rip.antimatter.gl.GL;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.nio.IntBuffer;

/** Draw straight into the window when the game does not need an offscreen effect. */
public final class Direct {
    /** The game's own picture while the window stands in for it. */
    private static Framebuffer window;
    /** The last frame went to the window, so the picture is an old one. */
    private static boolean old;

    private Direct() {
    }

    public static boolean displayed(Framebuffer f) { return old && f == Minecraft.getMinecraft().getFramebuffer(); }
    public static boolean isWindow(Framebuffer f) { return f == window; }

    /** The start of a frame. */
    public static void begin(Framebuffer f) {
        Minecraft mc = Minecraft.getMinecraft();
        old = !rip.antimatter.frame.WindowReturn.fullFrame()
                && (Feature.DIRECT.on() || Feature.PRESENT_DIRECT.on() && !rip.antimatter.core.Guard.blocked(Feature.DIRECT) && mc.theWorld != null && mc.currentScreen == null)
                && rip.antimatter.shading.Shaders.enabled() == null && OpenGlHelper.isFramebufferEnabled() && WindowState.allowed(mc) && f.framebufferWidth == mc.displayWidth && f.framebufferHeight == mc.displayHeight;
        window = old ? f : null;
        f.bindFramebuffer(true);
    }

    /** The end of a frame: it is there already, or copied as before. */
    public static void end(Framebuffer f, int w, int h) {
        if (window == null) {
            f.framebufferRender(w, h);
            return;
        }
        window = null;
        WindowState.restore(w, h);
    }

    /** Read the displayed frame without running the camera, mouse handling and GUI callbacks again. */
    public static boolean readWindow(Framebuffer f, int format, int type, IntBuffer out) {
        if (!old || f != Minecraft.getMinecraft().getFramebuffer()) return false;
        if (Feature.GL.on()) GL.flush();
        int framebuffer = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        if (framebuffer != 0) OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, 0);
        int previous = GL11.glGetInteger(GL11.GL_READ_BUFFER);
        try {
            GL11.glReadBuffer(window == f ? GL11.GL_BACK : GL11.GL_FRONT);
            GL11.glReadPixels(0, 0, f.framebufferTextureWidth, f.framebufferTextureHeight, format, type, out);
        } finally {
            GL11.glReadBuffer(previous);
            if (framebuffer != 0) OpenGlHelper.glBindFramebuffer(OpenGlHelper.GL_FRAMEBUFFER, framebuffer);
        }
        return true;
    }
}
