package ee.vance.antimatter.frame;

import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFWWindowIconifyCallback;
import org.lwjgl.glfw.GLFWWindowRefreshCallback;
import org.lwjgl.system.MemoryStack;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL30C.*;

/** Native buffers can be replaced when a window is restored. Use complete frames
 * on both sides of the swap until the new drawable has been filled. */
public final class WindowReturn {
    private static long handle;
    private static boolean focused = true, invalid;
    private static int width, height, refresh;

    private WindowReturn() {}

    private static void watch(long id) {
        handle = id;
        invalid = true;
        // Only take empty slots. Leave a loader's own callbacks in place.
        var icon = GLFWWindowIconifyCallback.create((w, hidden) -> { if (w == handle) invalid = true; });
        var prior = glfwSetWindowIconifyCallback(id, icon);
        if (prior != null) {
            glfwSetWindowIconifyCallback(id, prior);
            icon.free();
        }
        var repaint = GLFWWindowRefreshCallback.create(w -> { if (w == handle) invalid = true; });
        var previous = glfwSetWindowRefreshCallback(id, repaint);
        if (previous != null) {
            glfwSetWindowRefreshCallback(id, previous);
            repaint.free();
        }
    }

    static void begin(Minecraft mc) {
        var window = mc.getWindow();
        long id = window.getWindow();
        if (id == 0) return;
        if (handle != id) watch(id);
        boolean active = mc.isWindowActive() && window.getWidth() > 0 && window.getHeight() > 0;
        if (invalid || active != focused || width != window.getWidth() || height != window.getHeight()) {
            invalid = false;
            refresh = 3;
            ee.vance.antimatter.fg.FrameGen.windowChanged();
            focused = active;
            width = window.getWidth();
            height = window.getHeight();
            MouseHooks.RESAMPLER.clear();
        }
    }

    public static boolean fullFrame() { return !focused || refresh > 0; }

    static void present() {
        if (refresh == 0 || width <= 0 || height <= 0 || glfwGetCurrentContext() != handle) return;
        if (glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING) != 0) return;
        // Minecraft copies RGB and can leave the new alpha channel uninitialized.
        // Touch only the window alpha and restore the exact mask and scissor state.
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var mask = stack.malloc(4);
            glGetBooleanv(GL_COLOR_WRITEMASK, mask);
            boolean clipped = glIsEnabled(GL_SCISSOR_TEST);
            try {
                if (clipped) glDisable(GL_SCISSOR_TEST);
                glColorMask(false, false, false, true);
                glClearBufferfv(GL_COLOR, 0, stack.floats(0, 0, 0, 1));
            } finally {
                glColorMask(mask.get(0) != 0, mask.get(1) != 0, mask.get(2) != 0, mask.get(3) != 0);
                if (clipped) glEnable(GL_SCISSOR_TEST);
            }
        }
        // On X11 and Windows the new drawable can arrive one swap before focus.
        // Do not spend the two-buffer refresh while the game is still in the background.
        if (focused) refresh--;
    }
}
