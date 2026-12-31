package ee.vance.antimatter.start;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.early.FullscreenKey;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.system.MemoryStack;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.IntBuffer;

/**
 * Full screen or a window, switched at once while the game starts: with the player's key (F11) and the switches of the early
 * Video Settings. The game's own window class does it, first the object that opened the window, then the game's: so monitor,
 * mode, borderless or exclusive and the way back are the game's. The game itself would only do it with its first own frame.
 */
final class StartFull {
    /** How long the window system may take before it is asked again. */
    private static final long PATIENCE = 300_000_000L;

    private final FullscreenKey key;
    private Window window;
    private boolean on;
    private long asked;
    private int tries;

    StartFull(StartFiles files) {
        key = FullscreenKey.of(files.option("key_key.fullscreen", null), true);
    }

    boolean key(int place) {
        return key.key(place, place);
    }

    boolean mouse(int button) {
        return key.mouse(button);
    }

    /** The object that knows the window from now on. */
    void window(Window w) throws ReflectiveOperationException {
        window = w;
        on = (Boolean) get("fullscreenRequested");
    }

    /** What the player wants it to be. */
    boolean on() {
        return on;
    }

    /** False: there is no window object yet, or the system refused. */
    boolean set(boolean full) {
        tries = 0;
        return window != null && change(full);
    }

    private boolean change(boolean full) {
        try {
            boolean is = is();
            if (!is) place();
            put("fullscreen", is);
            put("fullscreenRequested", full);
            mode();
            on = (Boolean) get("fullscreenRequested");   // the old one again when the system refused
            asked = System.nanoTime();
            StartLog.log("full screen " + (full ? "on" : "off") + (on == full ? "" : " refused") + ", " + get("width") + "x" + get("height") + " at " + get("x") + "," + get("y"));
            return on == full;
        } catch (ReflectiveOperationException | RuntimeException e) {
            StartLog.log("full screen not switched: " + e);
            return false;
        }
    }

    /** Exclusive full screen or not: seen at once when it is on. */
    void exclusive(boolean yes) {
        if (window == null) return;
        try {
            if (get("exclusiveFullscreen").equals(yes)) return;
            put("exclusiveFullscreen", yes);
            if (on) change(true);
        } catch (ReflectiveOperationException | RuntimeException e) {
            StartLog.log("exclusive full screen not switched: " + e);
        }
    }

    /** The window system answers in its own time, and the key may be pressed again meanwhile: what counts is what was asked last. */
    void settle() {
        if (asked == 0 || System.nanoTime() - asked < PATIENCE) return;
        asked = 0;
        try {
            if (is() != on && tries++ < 3) change(on);
        } catch (ReflectiveOperationException e) {
            StartLog.log("full screen: " + e);
        }
    }

    private boolean is() throws ReflectiveOperationException {
        return (Boolean) get("borderlessFullscreen") || (SDLVideo.SDL_GetWindowFlags(window.handle()) & SDLVideo.SDL_WINDOW_FULLSCREEN) != 0;
    }

    /** The window may have been moved or made larger: the object hears of it only when the game reads the window's events. */
    private void place() throws ReflectiveOperationException {
        try (MemoryStack st = MemoryStack.stackPush()) {
            IntBuffer a = st.mallocInt(1), b = st.mallocInt(1);
            if (asked != 0) return;   // it is on its way back from full screen: the numbers are those it was given
            if (SDLVideo.SDL_GetWindowSize(window.handle(), a, b) && a.get(0) > 0 && b.get(0) > 0) {
                put("width", a.get(0));
                put("height", b.get(0));
            }
            if (SDLVideo.SDL_GetWindowPosition(window.handle(), a, b)) {
                put("x", a.get(0));
                put("y", b.get(0));
            }
        }
    }

    /** Window.setMode: for the game's object too, whose public way also tells parts of the game that are not there yet. It asks for the drawing thread. */
    private void mode() throws ReflectiveOperationException {
        Method m = Window.class.getDeclaredMethod("setMode");
        m.setAccessible(true);
        Field f = null;
        Object thread = null;
        if (!RenderSystem.isOnRenderThread()) {   // Linux: the first copy's picture has a thread of its own, one of the two works at a time
            f = RenderSystem.class.getDeclaredField("renderThread");
            f.setAccessible(true);
            thread = f.get(null);
            f.set(null, Thread.currentThread());
        }
        try {
            m.invoke(window);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException r) throw r;
            throw e;
        } finally {
            if (f != null) f.set(null, thread);
        }
    }

    Object get(String name) throws ReflectiveOperationException {
        return field(name).get(window);
    }

    private void put(String name, Object value) throws ReflectiveOperationException {
        field(name).set(window, value);
    }

    private static Field field(String name) throws ReflectiveOperationException {
        Field f = Window.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
