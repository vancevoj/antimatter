package ee.vance.antimatter.drc;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWCharCallback;
import org.lwjgl.glfw.GLFWCharModsCallback;
import org.lwjgl.glfw.GLFWCursorEnterCallback;
import org.lwjgl.glfw.GLFWDropCallback;
import org.lwjgl.glfw.GLFWFramebufferSizeCallback;
import org.lwjgl.glfw.GLFWKeyCallback;
import org.lwjgl.glfw.GLFWMouseButtonCallback;
import org.lwjgl.glfw.GLFWScrollCallback;
import org.lwjgl.glfw.GLFWWindowCloseCallback;
import org.lwjgl.glfw.GLFWWindowContentScaleCallback;
import org.lwjgl.glfw.GLFWWindowFocusCallback;
import org.lwjgl.glfw.GLFWWindowIconifyCallback;
import org.lwjgl.glfw.GLFWWindowMaximizeCallback;
import org.lwjgl.glfw.GLFWWindowPosCallback;
import org.lwjgl.glfw.GLFWWindowRefreshCallback;
import org.lwjgl.glfw.GLFWWindowSizeCallback;

import java.util.ArrayList;
import java.util.List;

/**
 * Event polling inside a frame without running the game's input handlers inside it.
 *
 * <p>{@code glfwPollEvents} runs every callback. Mid-frame, a key press could open a screen and a resize could free
 * the targets being drawn. For the poll's duration every window callback except cursor movement is swapped for a
 * recorder; the recorded events are replayed, in order, through the game's own callbacks at the start of the next
 * {@code flipFrame}, right before vanilla's own poll, which is where vanilla would have seen them anyway. Cursor
 * movement passes straight through: vanilla's handler only adds it up for the next frame. The recorders are built
 * once (no native closure per poll). Render thread only.
 */
final class InputDeferral {
    private interface Replay {
        void run();
    }

    private static final List<Replay> QUEUE = new ArrayList<>();
    private static boolean built;
    private static long deferred;

    // Game callbacks seen at the last swap-in (replay targets).
    private static GLFWKeyCallback key;
    private static GLFWCharCallback chr;
    private static GLFWCharModsCallback charMods;
    private static GLFWMouseButtonCallback button;
    private static GLFWScrollCallback scroll;
    private static GLFWDropCallback drop;
    private static GLFWWindowFocusCallback focus;
    private static GLFWFramebufferSizeCallback fbSize;
    private static GLFWWindowSizeCallback size;
    private static GLFWWindowPosCallback pos;
    private static GLFWCursorEnterCallback enter;
    private static GLFWWindowIconifyCallback iconify;
    private static GLFWWindowMaximizeCallback maximize;
    private static GLFWWindowRefreshCallback refresh;
    private static GLFWWindowContentScaleCallback scale;
    private static GLFWWindowCloseCallback close;

    // Recorders.
    private static GLFWKeyCallback rKey;
    private static GLFWCharCallback rChar;
    private static GLFWCharModsCallback rCharMods;
    private static GLFWMouseButtonCallback rButton;
    private static GLFWScrollCallback rScroll;
    private static GLFWDropCallback rDrop;
    private static GLFWWindowFocusCallback rFocus;
    private static GLFWFramebufferSizeCallback rFbSize;
    private static GLFWWindowSizeCallback rSize;
    private static GLFWWindowPosCallback rPos;
    private static GLFWCursorEnterCallback rEnter;
    private static GLFWWindowIconifyCallback rIconify;
    private static GLFWWindowMaximizeCallback rMaximize;
    private static GLFWWindowRefreshCallback rRefresh;
    private static GLFWWindowContentScaleCallback rScale;
    private static GLFWWindowCloseCallback rClose;

    private InputDeferral() {
    }

    private static void build() {
        built = true;
        rKey = GLFWKeyCallback.create((w, k, s, a, m) -> add(() -> {
            if (key != null) {
                key.invoke(w, k, s, a, m);
            }
        }));
        rChar = GLFWCharCallback.create((w, c) -> add(() -> {
            if (chr != null) {
                chr.invoke(w, c);
            }
        }));
        rCharMods = GLFWCharModsCallback.create((w, c, m) -> add(() -> {
            if (charMods != null) {
                charMods.invoke(w, c, m);
            }
        }));
        rButton = GLFWMouseButtonCallback.create((w, b, a, m) -> add(() -> {
            if (button != null) {
                button.invoke(w, b, a, m);
            }
        }));
        rScroll = GLFWScrollCallback.create((w, x, y) -> add(() -> {
            if (scroll != null) {
                scroll.invoke(w, x, y);
            }
        }));
        rDrop = GLFWDropCallback.create((w, count, names) -> {
            // The names live only during the callback: copy them now, replay with a fresh native array.
            String[] copy = new String[count];
            for (int i = 0; i < count; i++) {
                copy[i] = GLFWDropCallback.getName(names, i);
            }
            add(() -> {
                if (drop == null) {
                    return;
                }
                try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
                    org.lwjgl.PointerBuffer p = stack.mallocPointer(copy.length);
                    for (String s : copy) {
                        p.put(stack.UTF8(s));
                    }
                    p.flip();
                    drop.invoke(w, copy.length, p.address());
                }
            });
        });
        rFocus = GLFWWindowFocusCallback.create((w, f) -> add(() -> {
            if (focus != null) {
                focus.invoke(w, f);
            }
        }));
        rFbSize = GLFWFramebufferSizeCallback.create((w, x, y) -> add(() -> {
            if (fbSize != null) {
                fbSize.invoke(w, x, y);
            }
        }));
        rSize = GLFWWindowSizeCallback.create((w, x, y) -> add(() -> {
            if (size != null) {
                size.invoke(w, x, y);
            }
        }));
        rPos = GLFWWindowPosCallback.create((w, x, y) -> add(() -> {
            if (pos != null) {
                pos.invoke(w, x, y);
            }
        }));
        rEnter = GLFWCursorEnterCallback.create((w, e) -> add(() -> {
            if (enter != null) {
                enter.invoke(w, e);
            }
        }));
        rIconify = GLFWWindowIconifyCallback.create((w, i) -> add(() -> {
            if (iconify != null) {
                iconify.invoke(w, i);
            }
        }));
        rMaximize = GLFWWindowMaximizeCallback.create((w, m) -> add(() -> {
            if (maximize != null) {
                maximize.invoke(w, m);
            }
        }));
        rRefresh = GLFWWindowRefreshCallback.create(w -> add(() -> {
            if (refresh != null) {
                refresh.invoke(w);
            }
        }));
        rScale = GLFWWindowContentScaleCallback.create((w, x, y) -> add(() -> {
            if (scale != null) {
                scale.invoke(w, x, y);
            }
        }));
        rClose = GLFWWindowCloseCallback.create(w -> add(() -> {
            if (close != null) {
                close.invoke(w);
            }
        }));
    }

    private static void add(Replay r) {
        QUEUE.add(r);
        deferred++;
    }

    /** glfwPollEvents with every callback but cursor movement recorded for later. */
    static void poll(long window) {
        if (!built) {
            build();
        }
        key = GLFW.glfwSetKeyCallback(window, rKey);
        chr = GLFW.glfwSetCharCallback(window, rChar);
        charMods = GLFW.glfwSetCharModsCallback(window, rCharMods);
        button = GLFW.glfwSetMouseButtonCallback(window, rButton);
        scroll = GLFW.glfwSetScrollCallback(window, rScroll);
        drop = GLFW.glfwSetDropCallback(window, rDrop);
        focus = GLFW.glfwSetWindowFocusCallback(window, rFocus);
        fbSize = GLFW.glfwSetFramebufferSizeCallback(window, rFbSize);
        size = GLFW.glfwSetWindowSizeCallback(window, rSize);
        pos = GLFW.glfwSetWindowPosCallback(window, rPos);
        enter = GLFW.glfwSetCursorEnterCallback(window, rEnter);
        iconify = GLFW.glfwSetWindowIconifyCallback(window, rIconify);
        maximize = GLFW.glfwSetWindowMaximizeCallback(window, rMaximize);
        refresh = GLFW.glfwSetWindowRefreshCallback(window, rRefresh);
        scale = GLFW.glfwSetWindowContentScaleCallback(window, rScale);
        close = GLFW.glfwSetWindowCloseCallback(window, rClose);
        try {
            GLFW.glfwPollEvents();
        } finally {
            GLFW.glfwSetKeyCallback(window, key);
            GLFW.glfwSetCharCallback(window, chr);
            GLFW.glfwSetCharModsCallback(window, charMods);
            GLFW.glfwSetMouseButtonCallback(window, button);
            GLFW.glfwSetScrollCallback(window, scroll);
            GLFW.glfwSetDropCallback(window, drop);
            GLFW.glfwSetWindowFocusCallback(window, focus);
            GLFW.glfwSetFramebufferSizeCallback(window, fbSize);
            GLFW.glfwSetWindowSizeCallback(window, size);
            GLFW.glfwSetWindowPosCallback(window, pos);
            GLFW.glfwSetCursorEnterCallback(window, enter);
            GLFW.glfwSetWindowIconifyCallback(window, iconify);
            GLFW.glfwSetWindowMaximizeCallback(window, maximize);
            GLFW.glfwSetWindowRefreshCallback(window, refresh);
            GLFW.glfwSetWindowContentScaleCallback(window, scale);
            GLFW.glfwSetWindowCloseCallback(window, close);
        }
    }

    /** At the head of flipFrame: hand every recorded event to the game, in order. */
    static void replay() {
        if (QUEUE.isEmpty()) {
            return;
        }
        List<Replay> run = new ArrayList<>(QUEUE);
        QUEUE.clear();
        for (Replay r : run) {
            r.run();
        }
    }

    static long deferredTotal() {
        return deferred;
    }
}
