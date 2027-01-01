package ee.vance.antimatter.early;

import java.util.function.Consumer;
import java.util.function.Function;
import org.lwjgl.glfw.GLFWCharCallback;
import org.lwjgl.glfw.GLFWKeyCallback;
import org.lwjgl.glfw.GLFWMouseButtonCallback;
import org.lwjgl.glfw.GLFWScrollCallback;
import org.lwjgl.system.Callback;
import net.minecraftforge.fml.loading.FMLConfig;
import net.minecraftforge.fml.loading.ImmediateWindowHandler;
import static org.lwjgl.glfw.GLFW.*;

/** Request the standard Forge window at game entry, while its GL context is still available. */
public final class StartDisplay {
    private static long display;
    private StartDisplay() { }

    /** Forge passes this tick to its background bootstrap wait loop. */
    public static Runnable progress(Runnable fallback) {
        if (display == 0 || !InstantWindow.showing()) return fallback;
        return () -> {
            if (InstantWindow.showing()) InstantWindow.pulse();
            else fallback.run();
        };
    }

    /** After the game takes its window but before it installs input, the mod
     * loader drives a second loop. Keep its actions and replace only the picture. */
    public static void gather(Runnable fallback, Consumer<Runnable> load) {
        long id = display;
        display = 0;
        if (id == 0 || !InstantWindow.showing() || glfwGetCurrentContext() != id) {
            load.accept(fallback);
            return;
        }
        double[] x = {0}, y = {0};
        int[] w = {0}, h = {0}, fw = {0}, fh = {0};
        var buttonHook = GLFWMouseButtonCallback.create((win, button, action, mods) -> {
            glfwGetCursorPos(win, x, y);
            InstantWindow.press(x[0], y[0], button, action);
        });
        var keyHook = GLFWKeyCallback.create((win, key, scan, action, mods) -> Instant.navKey(key, action, mods));
        var textHook = GLFWCharCallback.create((win, cp) -> Instant.navChar(cp));
        var wheelHook = GLFWScrollCallback.create((win, dx, dy) -> Instant.navScroll(dy));
        var mouse = glfwSetMouseButtonCallback(id, buttonHook);
        var keys = glfwSetKeyCallback(id, keyHook);
        var text = glfwSetCharCallback(id, textHook);
        var wheel = glfwSetScrollCallback(id, wheelHook);
        try {
            load.accept(new Runnable() {
                long nextPoll, nextDraw;

                @Override public void run() {
                    if (!InstantWindow.showing()) {
                        fallback.run();
                        return;
                    }
                    long now = System.nanoTime();
                    if (now < nextPoll) return;
                    nextPoll = now + 8_000_000L;
                    glfwPollEvents();
                    if (now < nextDraw) return;
                    nextDraw = now + 16_666_667L;
                    glfwGetWindowSize(id, w, h);
                    glfwGetFramebufferSize(id, fw, fh);
                    glfwGetCursorPos(id, x, y);
                    InstantWindow.picture(0, fw[0], fh[0], w[0], h[0], x[0], y[0]);
                    if (InstantWindow.showing()) glfwSwapBuffers(id);
                }
            });
        } finally {
            restore(buttonHook, mouse, cb -> glfwSetMouseButtonCallback(id, cb));
            restore(keyHook, keys, cb -> glfwSetKeyCallback(id, cb));
            restore(textHook, text, cb -> glfwSetCharCallback(id, cb));
            restore(wheelHook, wheel, cb -> glfwSetScrollCallback(id, cb));
        }
    }

    // A loader may install its own callback during initialization.
    private static <T extends Callback> void restore(T installed, T previous, Function<T, T> set) {
        T current = set.apply(previous);
        if (current != null && current.address() == installed.address()) installed.free();
        else set.apply(current);
    }

    static long take(int width, int height) {
        if (!FMLConfig.getBoolConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_CONTROL)) return 0;
        if (!"fmlearlywindow".equals(FMLConfig.getConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_PROVIDER))) return -1;
        return display = ImmediateWindowHandler.setupMinecraftWindow(() -> width, () -> height, () -> "Minecraft", () -> 0L);
    }
}
