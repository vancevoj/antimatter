package ee.vance.antimatter.client;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;

import java.util.Locale;
import java.util.function.LongSupplier;

/**
 * {@code gl.fullContext} (opt-in): the game window's OpenGL context is asked for the highest core version first, the way
 * FML's own early window does (4.6, 4.5, ... down), and only then for what vanilla and the mods asked for. With FML's
 * early window off (packs with a custom loading screen) vanilla's Window creates the context from its own 3.2 hints;
 * a 3.2 request gets the newest version from NVIDIA and from Mesa, but a mod that raises the request to 3.3 (Veil) gets
 * exactly 3.3 from NVIDIA, and every renderer that looks at the version then takes its old path (Flywheel falls back to
 * no instancing at all). Never below what was asked for; the profile and every other hint stay as set. Not on macOS
 * (Apple hands out 4.1 for any core request, and a failed try can show a window there).
 */
public final class FullContext {
    private static final int[][] VERSIONS = {{4, 6}, {4, 5}, {4, 4}, {4, 3}, {4, 2}, {4, 1}, {4, 0}, {3, 3}};
    private static int askedMajor = -1;
    private static int askedMinor = -1;
    private static int askedProfile = -1;

    private FullContext() {
    }

    /** A context hint of vanilla's Window (after any mod changed it): the request we never go below. */
    public static void hint(int hint, int value) {
        if (hint == GLFW.GLFW_CONTEXT_VERSION_MAJOR) {
            askedMajor = value;
        } else if (hint == GLFW.GLFW_CONTEXT_VERSION_MINOR) {
            askedMinor = value;
        } else if (hint == GLFW.GLFW_OPENGL_PROFILE) {
            askedProfile = value;
        }
    }

    /** Creates the window through {@code create} (vanilla's handoff), trying the higher versions first. */
    public static long create(LongSupplier create) {
        if (!Feature.GL_FULL_CONTEXT.on() || askedMajor < 0 || askedMinor < 0 || askedProfile != GLFW.GLFW_OPENGL_CORE_PROFILE
                || org.lwjgl.system.Platform.get() == org.lwjgl.system.Platform.MACOSX) {
            return create.getAsLong();
        }
        return create(create, askedMajor, askedMinor);
    }

    /** The early window becomes the game window. A forward-compatible 3.2 request can cap every later draw at 3.2. */
    public static long early(LongSupplier create) {
        if (org.lwjgl.system.Platform.get() == org.lwjgl.system.Platform.MACOSX) return create.getAsLong();
        return create(create, 3, 2);
    }

    private static long create(LongSupplier create, int askedMajor, int askedMinor) {
        int asked = askedMajor * 10 + askedMinor;
        StringBuilder failed = new StringBuilder();
        for (int[] v : VERSIONS) {
            if (v[0] * 10 + v[1] <= asked) {
                break; // what was asked for (or below) goes through vanilla's own request below
            }
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, v[0]);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, v[1]);
            GLFWErrorCallback quiet = GLFWErrorCallback.create((error, description) -> { });
            GLFWErrorCallback previous = GLFW.glfwSetErrorCallback(quiet);
            long window = 0;
            try {
                window = create.getAsLong();
            } catch (Throwable t) {
                window = 0;
            } finally {
                GLFW.glfwSetErrorCallback(previous);
                quiet.free();
            }
            if (window != 0) {
                Log.info(String.format(Locale.ROOT, "Full GL context: asked for %d.%d core (the game and its mods asked for %d.%d)%s",
                        v[0], v[1], askedMajor, askedMinor, failed.length() == 0 ? "" : ", not available: " + failed));
                return window;
            }
            failed.append(failed.length() == 0 ? "" : ", ").append(v[0]).append('.').append(v[1]);
        }
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, askedMajor);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, askedMinor);
        Log.info("Full GL context: none above " + askedMajor + "." + askedMinor + " available (" + failed + "), the requested one is used");
        return create.getAsLong();
    }
}
