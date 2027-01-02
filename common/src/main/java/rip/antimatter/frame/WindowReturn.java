package rip.antimatter.frame;

import rip.antimatter.core.Feature;
import rip.antimatter.gl.GL;
import rip.antimatter.scale.FrameGen;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.Display;

import static org.lwjgl.opengl.GL11.*;

/** A remapped native drawable can have fresh storage on either side of a swap.
 * Keep a complete frame in the game's framebuffer until both sides have been shown. */
public final class WindowReturn {
    private static boolean visible = true, active = true;
    private static int refresh;
    private static boolean resume;

    private WindowReturn() {}

    public static void begin() {
        if (!visible) Display.processMessages();
        boolean mapped = Display.isVisible() && Display.getWidth() > 0 && Display.getHeight() > 0;
        boolean focus = mapped && Display.isActive();
        resume = focus && !active;
        if (mapped != visible || focus != active) {
            refresh = 3;
            FrameGen.reset();
        }
        visible = mapped;
        active = focus;
    }

    static boolean regainedFocus() { return resume; }

    public static boolean fullFrame() { return !active || refresh > 0; }

    public static void present() {
        if (refresh == 0 && visible) return;
        if (!visible) {
            // LWJGL 2 normally processes map events *after* the swap. Poll first
            // here so the finished frame can be shown on the very first update.
            Display.processMessages();
            if (!Display.isVisible()) return;
        }
        if (Display.getWidth() <= 0 || Display.getHeight() <= 0) return;
        if (Feature.GL.on()) GL.flush();
        if (OpenGlHelper.isFramebufferEnabled() && glGetInteger(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_BINDING) != 0) return;
        // The vanilla final blit writes RGB only. On a newly acquired buffer the
        // compositor must not see zero alpha over a complete picture.
        if (glGetInteger(GL_ALPHA_BITS) > 0) {
            glPushAttrib(GL_COLOR_BUFFER_BIT | GL_SCISSOR_BIT);
            try {
                glDisable(GL_SCISSOR_TEST);
                glColorMask(false, false, false, true);
                glClearColor(0, 0, 0, 1);
                glClear(GL_COLOR_BUFFER_BIT);
            } finally {
                glPopAttrib();
            }
        }
        if (refresh > 0 && visible && active) refresh--;
    }
}
