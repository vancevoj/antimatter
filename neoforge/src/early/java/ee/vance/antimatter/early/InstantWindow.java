package ee.vance.antimatter.early;

import net.neoforged.fml.earlydisplay.DisplayWindow;
import net.neoforged.fml.loading.FMLConfig;
import net.neoforged.neoforgespi.earlywindow.ImmediateWindowProvider;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.Platform;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL32C.*;

/**
 * FML's early window with the home screen drawn into it. Everything is FML's own {@link DisplayWindow} (window, GL
 * context, hand-over to the game, crash dialogs); this only replaces its render tick with a replay of the recorded
 * home screen while one matches this launch. Any failure, any mismatch, or no recording: FML's window as usual.
 */
public final class InstantWindow implements ImmediateWindowProvider {
    static final String NAME = "antimatter";
    private static final Object POLL = new Object();

    private final DisplayWindow fml = new DisplayWindow();
    private Field windowTick;
    private ScheduledExecutorService scheduler;
    private Semaphore renderLock;
    private Future<?> initRender;
    private long window;
    private final CompletableFuture<Void> takeover = new CompletableFuture<>();
    private volatile boolean handoff, handedOff, takenOver, abandoned, closed;
    private Replayer rep;
    private int fbW, fbH;
    private long nextFrame;
    /** A key or a mouse button since the last frame. */
    private volatile boolean pressed;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Runnable initialize(String[] arguments) {
        fullKey = FullscreenKey.of(Instant.option("key_key.fullscreen", null), false);
        // FML just saved our name into fml.toml; put its own back so the file never keeps ours.
        try {
            FMLConfig.updateConfig(FMLConfig.ConfigValue.EARLY_WINDOW_PROVIDER, EarlyBootstrap.FML_PROVIDER);
        } catch (Throwable ignored) {
            // best effort
        }
        fml.initialize(arguments);
        if (Instant.controlOverridden) {
            // FML saves its whole config while it opens the window; keep the pack's choice in the file.
            try {
                FMLConfig.updateConfig(FMLConfig.ConfigValue.EARLY_WINDOW_CONTROL, Boolean.FALSE);
            } catch (Throwable ignored) {
                // best effort
            }
        }
        Instant.window = this;
        Instant.mark("early.window");
        if (Instant.wantsFullscreen()) {
            fullscreenNow();
        }
        try {
            Class<?> c = DisplayWindow.class;
            windowTick = field(c, "windowTick");
            scheduler = (ScheduledExecutorService) field(c, "renderScheduler").get(fml);
            renderLock = (Semaphore) field(c, "renderLock").get(fml);
            initRender = (Future<?>) field(c, "initializationFuture").get(fml);
            window = (Long) field(c, "window").get(fml);
            if (window != 0) {
                GLFW.glfwSetKeyCallback(window, this::onKey); // FML's own picture has the key too
                if (Platform.get() == Platform.LINUX) {
                    listening = scheduler.scheduleWithFixedDelay(this::listen, 16, 16, TimeUnit.MILLISECONDS);
                }
            }
            if (Instant.sceneFuture() != null && window != 0) {
                scheduler.schedule(this::tryTakeover, 2, TimeUnit.MILLISECONDS);
            } else {
                takeover.complete(null);
            }
        } catch (Throwable t) {
            Instant.log("instant home not possible with this FML early window: " + t);
            takeover.complete(null);
        }
        return this::periodicTick;
    }

    // ---------------------------------------------------------------- full screen or a window

    /** The game's own window once it is there: from then on it does the switching, so that it always knows what it is. */
    public interface GameWindow {
        /** wish: what the player asked for, or null. now: at once, else with the game's next frame. False: not ready yet. */
        boolean full(Boolean wish, boolean now);

        boolean full();
    }

    /** How long a window may take to have its new size: until then the size that was asked for counts. */
    private static final long SETTLE = 500_000_000L;

    private FullscreenKey fullKey;
    /** Asked for with the key or the switch in the early Video Settings, until the thread that works with the window does it. */
    private volatile Boolean wish;
    /** The size and place the window has when it is not full screen, noted when it became so. */
    private volatile int[] windowed;
    private volatile long leftAt = System.nanoTime() - SETTLE;
    private volatile boolean touched;

    /** The longest time in which nobody listened to keys and the mouse: that long one of them could have waited. For the log. */
    private long heard, deaf, deafAt;

    void hear() {
        long t = System.nanoTime();
        if (heard != 0 && t - heard > deaf) {
            deaf = t - heard;
            deafAt = heard;
        }
        heard = t;
    }

    String waited() {
        return String.format(java.util.Locale.ROOT, "a key waited %d ms at most, %.1f s before now", deaf / 1_000_000, (System.nanoTime() - deafAt) / 1e9);
    }

    /** Any thread: does it as soon as the window's own thread comes by. */
    void askFull(boolean on) {
        wish = on;
    }

    private volatile ScheduledFuture<?> listening;

    /** Linux: as long as FML draws its own picture, its thread hears the key too. The main one is busy for seconds with finding the mods. */
    private void listen() {
        if (handoff || closed) {
            ScheduledFuture<?> l = listening;
            if (l != null) {
                l.cancel(false);
            }
            return;
        }
        if (takenOver && !abandoned || !renderLock.tryAcquire()) {
            return;
        }
        try {
            synchronized (POLL) {
                GLFW.glfwPollEvents();
                hear();
                switchIfAsked();
            }
        } finally {
            renderLock.release();
        }
    }

    private void onKey(long win, int key, int place, int action, int mods) {
        pressed = true;
        if (fullKey.key(key, place)) {
            if (action == GLFW.GLFW_PRESS) {
                Boolean w = wish;
                askFull(!(w != null ? w : isFull()));
            }
            return; // as in the game: this key is for nothing else
        }
        Instant.navKey(key, action, mods);
    }

    boolean isFull() {
        GameWindow g = Instant.gameWindow;
        return g != null ? g.full() : window != 0 && GLFW.glfwGetWindowMonitor(window) != 0;
    }

    /** Whether the switch in the early Video Settings may show what the window is: nothing is asked for and not done yet. */
    boolean settled() {
        return wish == null;
    }

    /** On the thread that may work with the window (Linux: the one that draws; elsewhere the one that made it). */
    private void switchIfAsked() {
        GameWindow g = Instant.gameWindow;
        Boolean w = wish;
        if (g != null) {
            boolean did = true;
            try {
                did = g.full(w, true); // without a wish too: the game's own key only notes what its next frame does
            } catch (Throwable t) {
                Instant.log("could not switch full screen: " + t);
            }
            if (did && w != null) {
                done(w);
            }
            return;
        }
        if (w == null || window == 0) {
            return;
        }
        try {
            boolean is = GLFW.glfwGetWindowMonitor(window) != 0;
            if (w && !is) {
                goFull(window, geometry());
            } else if (!w && is) {
                leaveFull();
            }
        } catch (Throwable t) {
            Instant.log("could not switch full screen: " + t);
        }
        touched = true;
        done(w);
        Instant.fullscreenIs(isFull(), true);
    }

    private void done(Boolean w) {
        if (w == wish) {
            wish = null;
        }
    }

    /** While the game's own frames are drawn: it switches with the end of one. */
    void switchWithFrame() {
        GameWindow g = Instant.gameWindow;
        Boolean w = wish;
        if (g != null && w != null && g.full(w, false)) {
            done(w);
        }
    }

    /** The window's size and place now, or the ones it was just given. */
    private int[] geometry() throws ReflectiveOperationException {
        int[] g = windowed;
        if (g != null && System.nanoTime() - leftAt < SETTLE) {
            return g;
        }
        return new int[]{(Integer) field(DisplayWindow.class, "winX").get(fml), (Integer) field(DisplayWindow.class, "winY").get(fml),
                (Integer) field(DisplayWindow.class, "winWidth").get(fml), (Integer) field(DisplayWindow.class, "winHeight").get(fml)};
    }

    /** The player plays fullscreen: the early window goes fullscreen at once, so the home screen is laid out for it. */
    private void fullscreenNow() {
        try {
            goFull((Long) field(DisplayWindow.class, "window").get(fml), geometry());
        } catch (Throwable t) {
            Instant.log("could not open the early window fullscreen: " + t);
        }
    }

    /**
     * The same monitor and mode the game would take (the monitor the window is on, options.txt's fullscreenResolution when
     * that mode exists, else the monitor's current one); the game's window then keeps it (InstantWindowModeMixin), so
     * there is no windowed step in between.
     */
    private void goFull(long w, int[] g) {
        long mon = monitorOf(g);
        org.lwjgl.glfw.GLFWVidMode vm = mon == 0 ? null : GLFW.glfwGetVideoMode(mon);
        if (w == 0 || vm == null) {
            return;
        }
        int mw = vm.width(), mh = vm.height(), hz = vm.refreshRate();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)x(\\d+)(?:@(\\d+)(?::(\\d+))?)?")
                .matcher(Instant.option("fullscreenResolution", ""));
        if (m.matches()) {
            int ww = Integer.parseInt(m.group(1)), wh = Integer.parseInt(m.group(2)), whz = m.group(3) == null ? 60 : Integer.parseInt(m.group(3));
            org.lwjgl.glfw.GLFWVidMode.Buffer modes = GLFW.glfwGetVideoModes(mon);
            for (int i = 0; modes != null && i < modes.limit(); i++) {
                org.lwjgl.glfw.GLFWVidMode v = modes.get(i);
                if (v.width() == ww && v.height() == wh && v.refreshRate() == whz) {
                    mw = ww;
                    mh = wh;
                    hz = whz;
                }
            }
        }
        windowed = g;
        GLFW.glfwSetWindowMonitor(w, mon, 0, 0, mw, mh, hz);
        Instant.log(String.format(java.util.Locale.ROOT, "window geometry: early window fullscreen %dx%d@%d; "
                + "windowed size kept for leaving fullscreen %dx%d at %d,%d", mw, mh, hz, g[2], g[3], g[0], g[1]));
    }

    /** The size and place for leaving full screen on the monitor it is on. */
    private int[] back() {
        long mon = GLFW.glfwGetWindowMonitor(window);
        org.lwjgl.glfw.GLFWVidMode vm = mon == 0 ? null : GLFW.glfwGetVideoMode(mon);
        if (vm == null) {
            return windowed;
        }
        int[] mx = new int[1], my = new int[1];
        GLFW.glfwGetMonitorPos(mon, mx, my);
        return windowed = WindowPlace.leaving(windowed, new int[]{mx[0], my[0], vm.width(), vm.height()});
    }

    private void leaveFull() {
        int[] g = back();
        leftAt = System.nanoTime();
        GLFW.glfwSetWindowMonitor(window, 0L, g[0], g[1], g[2], g[3], GLFW.GLFW_DONT_CARE);
        Instant.log("window geometry: early window " + g[2] + "x" + g[3] + " at " + g[0] + "," + g[1] + ", no longer fullscreen");
    }

    /** Screen.findBestMonitor's choice: the monitor holding most of the window (the primary one when none does). */
    private static long monitorOf(int[] g) {
        long first = GLFW.glfwGetPrimaryMonitor();
        org.lwjgl.PointerBuffer mons = GLFW.glfwGetMonitors();
        java.util.List<Long> ids = new java.util.ArrayList<>();
        java.util.List<int[]> places = new java.util.ArrayList<>();
        for (int i = 0; mons != null && i < mons.limit(); i++) {
            org.lwjgl.glfw.GLFWVidMode vm = GLFW.glfwGetVideoMode(mons.get(i));
            if (vm != null) {
                int[] mx = new int[1], my = new int[1];
                GLFW.glfwGetMonitorPos(mons.get(i), mx, my);
                ids.add(mons.get(i));
                places.add(new int[]{mx[0], my[0], vm.width(), vm.height()});
            }
        }
        int best = WindowPlace.monitor(g, places.toArray(new int[0][]));
        return best < 0 ? first : ids.get(best);
    }

    /**
     * What the game's window has to begin as: the early window's own state when Antimatter or the player set it, null when
     * the game decides as always.
     */
    Boolean stateForGame() {
        boolean full = window != 0 && GLFW.glfwGetWindowMonitor(window) != 0;
        return touched || full && windowed != null ? (Boolean) full : null;
    }

    /** Whether the player switched before the game read or could read its options. */
    boolean touched() {
        return touched;
    }

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /** On FML's render thread, after FML set up its renderer: wait for the scene without blocking FML's frames. */
    private void tryTakeover() {
        if (handoff) {
            takeover.complete(null);
            return;
        }
        CompletableFuture<Scene> f = Instant.sceneFuture();
        CompletableFuture<VanillaTitle> v = Instant.vanillaFuture();
        CompletableFuture<Scene> x = Instant.extrasFuture();
        if (!initRender.isDone() || !f.isDone() || !v.isDone() || (x != null && !x.isDone())) {
            scheduler.schedule(this::tryTakeover, 4, TimeUnit.MILLISECONDS);
            return;
        }
        if (!renderLock.tryAcquire()) {
            scheduler.schedule(this::tryTakeover, 4, TimeUnit.MILLISECONDS);
            return;
        }
        try {
            GLFW.glfwMakeContextCurrent(window);
            // Paced by itself. With it a window nobody can see just now makes this thread wait up to a second for every
            // picture, and no key or click is heard meanwhile. FML takes it off for the same time from its hand-over on.
            GLFW.glfwSwapInterval(0);
            int[] w = new int[1], h = new int[1];
            GLFW.glfwGetFramebufferSize(window, w, h);
            int[] ww = new int[1], wh = new int[1];
            GLFW.glfwGetWindowSize(window, ww, wh);
            // The recording when it matches this launch exactly (it then hands over pixel for pixel), otherwise the
            // vanilla-style title from the game's own assets, laid out for this window.
            Scene s = f.getNow(null);
            String why = null;
            if (s != null && (w[0] != s.fbW || h[0] != s.fbH)) {
                why = "window " + w[0] + "x" + h[0] + ", recording " + s.fbW + "x" + s.fbH;
            } else if (s != null && !Instant.glKey().equals(s.glRenderer)) {
                why = "different GL driver than the recording";
            }
            if (s == null || why != null) {
                if (why != null) {
                    Instant.log("recording not used (" + why + ")" + (Instant.menuMods() == null ? ", the vanilla-style title instead" : ""));
                }
                s = Instant.customTitle(w[0], h[0], ww[0], wh[0]);
                if (s == null) {
                    s = Instant.synthetic(w[0], h[0], ww[0], wh[0]);
                }
                if (s == null) {
                    Instant.refused(Instant.menuMods() != null ? "custom menu mod " + Instant.menuMods() + ": waiting for its screen"
                            : "no recording and the game's own title assets were not found");
                    waitWith();
                    return;
                }
            } else {
                Instant.useRecordingSplash(s);
                Instant.noteShown(true, false);
                if (Instant.menuMods() != null) {
                    Instant.log("showing recorded custom title (" + Instant.menuMods() + ")");
                }
            }
            fbW = w[0];
            fbH = h[0];
            Replayer r = new Replayer(s);
            try {
                r.init();
            } catch (Throwable t) {
                r.delete();
                throw t;
            }
            rep = r;
            Instant.startShowing(r, window);
            // FML's window has no mouse callbacks; ours queues clicks until the game installs its own at the hand-over.
            GLFW.glfwSetMouseButtonCallback(window, (win, button, action, mods) -> {
                pressed = true;
                Instant.onButton(win, button, action);
            });
            GLFW.glfwSetScrollCallback(window, (win, dx, dy) -> Instant.navScroll(dy));
            // Use the same callback slot as InputConstants.setupKeyboardCallbacks. GLFW can invoke
            // both character callbacks for one keystroke if the old one survives the handover.
            GLFW.glfwSetCharModsCallback(window, (win, cp, mods) -> Instant.navChar(cp));
            drawFrame(0);
            GLFW.glfwSwapBuffers(window);
            Instant.firstFrame();
            ScheduledFuture<?> fmlTick = (ScheduledFuture<?>) windowTick.get(fml);
            if (fmlTick != null) {
                fmlTick.cancel(false);
            }
            ScheduledFuture<?> ours = scheduler.scheduleAtFixedRate(this::frame, 16, 16, TimeUnit.MILLISECONDS);
            windowTick.set(fml, ours);
            takenOver = true;
        } catch (Throwable t) {
            Instant.refused("could not start the replay: " + t);
            if (rep != null) {
                rep.delete();
                rep = null;
            }
        } finally {
            GLFW.glfwMakeContextCurrent(0L);
            renderLock.release();
            takeover.complete(null);
        }
    }

    // ---------------------------------------------------------------- the loading screen, when there is no home screen

    /** Draws instead of FML from now on. Null: FML does. */
    private volatile LoadingWindow waits;
    private boolean gaveLoading;

    /** On FML's render thread, with the window's context: Antimatter's loading screen takes the place of FML's picture. */
    private void waitWith() {
        if (!LoadingWindow.wanted()) {
            return;
        }
        try {
            LoadingWindow l = new LoadingWindow();
            waitFrame(l);
            ScheduledFuture<?> fmlTick = (ScheduledFuture<?>) windowTick.get(fml);
            if (fmlTick != null) {
                fmlTick.cancel(false);
            }
            waits = l;
            windowTick.set(fml, scheduler.scheduleAtFixedRate(this::waitFrame, 16, 16, TimeUnit.MILLISECONDS));
        } catch (Throwable t) {
            Instant.log("the loading screen stays FML's: " + t);
        }
    }

    private void waitFrame() {
        LoadingWindow l = waits;
        if (handoff || closed || l == null || System.nanoTime() < nextFrame || !renderLock.tryAcquire()) {
            return;
        }
        try {
            GLFW.glfwMakeContextCurrent(window);
            waitFrame(l);
        } catch (Throwable t) {
            abandonOnRenderThread("loading screen failed: " + t);
            waits = null;
        } finally {
            GLFW.glfwMakeContextCurrent(0L);
            renderLock.release();
        }
    }

    /** One picture, and when the next one is due: at most a quarter of a thread's time, for software renderers. */
    private void waitFrame(LoadingWindow l) {
        long from = System.nanoTime();
        int[] w = new int[1], h = new int[1];
        GLFW.glfwGetFramebufferSize(window, w, h);
        if (w[0] > 0 && h[0] > 0) {
            l.draw(w[0], h[0]);
            glFinish();
            long cost = System.nanoTime() - from;
            nextFrame = from + Math.max(15_000_000L, Math.min(4 * cost, 500_000_000L));
            GLFW.glfwSwapBuffers(window);
        }
    }

    /** The game draws the loading screen itself from here on, and goes on with this one's. Null: there was none. */
    GlowLoading takeLoading() {
        LoadingWindow l = waits;
        waits = null;
        if (l == null) {
            return null;
        }
        gaveLoading = true;
        l.delete();
        return l.look;
    }

    /**
     * One frame on FML's render thread, before the game owns the window. Paced by its own cost: a frame may use at most
     * a quarter of this thread's time, so a software renderer does not take CPU from loading (on a GPU: every 16 ms).
     * Keys and the mouse are heard in between too, and what they change is drawn at once: a single slow frame (the first
     * one can take a second) must not make them wait.
     */
    private void frame() {
        if (handoff || abandoned || closed) {
            return;
        }
        long start = System.nanoTime();
        boolean due = start >= nextFrame, hears = Platform.get() == Platform.LINUX;
        if (!due && !hears || !renderLock.tryAcquire()) {
            return;
        }
        try {
            if (due) {
                GLFW.glfwMakeContextCurrent(window);
            }
            // Linux (X11, Wayland) lets this thread pump the window's events, so hover and clicks work from the first
            // frame. Elsewhere events wait for the game's thread (from the window hand-over on).
            if (hears) {
                synchronized (POLL) {
                    GLFW.glfwPollEvents();
                    hear();
                    switchIfAsked();
                }
            }
            if (!due) {
                if (!pressed && sizeStill()) {
                    return;
                }
                GLFW.glfwMakeContextCurrent(window);
            }
            pressed = false;
            if (fitToWindow() == null) {
                abandonOnRenderThread("the window was resized and no vanilla-style title is available");
                return;
            }
            drawFrame(0);
            // The frame's real cost (a software renderer draws here), without the wait for the display.
            glFinish();
            long cost = System.nanoTime() - start;
            nextFrame = start + Math.max(15_000_000L, Math.min(4 * cost, cost + 500_000_000L));
            GLFW.glfwSwapBuffers(window);
            if (Instant.quitRequested()) {
                quitNow();
            }
        } catch (Throwable t) {
            abandonOnRenderThread("replay failed: " + t);
        } finally {
            GLFW.glfwMakeContextCurrent(0L);
            renderLock.release();
        }
    }

    /**
     * The replay for the window as it is now: after a resize (or fullscreen switch) the vanilla-style title is laid out
     * again for the new size (a recording only fits its own size). Needs the context current. Null when not possible.
     */
    Replayer fitToWindow() {
        if (rep == null) {
            return null;
        }
        if (sizeStill() && !Instant.modsChanged(rep.scene())) {
            return rep;
        }
        int[] w = new int[1], h = new int[1], ww = new int[1], wh = new int[1];
        GLFW.glfwGetFramebufferSize(window, w, h);
        GLFW.glfwGetWindowSize(window, ww, wh);
        if (w[0] <= 0 || h[0] <= 0) {
            return rep;
        }
        if (w[0] != fbW || h[0] != fbH) {
            Instant.log("window geometry: the window is now " + w[0] + "x" + h[0] + " (was " + fbW + "x" + fbH + "), early screen laid out again");
        }
        Scene s = Instant.synthetic(w[0], h[0], ww[0], wh[0]);
        if (s == null) {
            // Only a recording of the pack's own title: it stays, stretched to the new size, rather than FML's picture.
            fbW = w[0];
            fbH = h[0];
            return rep;
        }
        Replayer r = new Replayer(s);
        try {
            r.init();
        } catch (Throwable t) {
            r.delete();
            return null;
        }
        rep.delete();
        rep = r;
        fbW = w[0];
        fbH = h[0];
        Instant.replaced(r);
        return r;
    }

    private boolean sizeStill() {
        int[] w = new int[1], h = new int[1];
        GLFW.glfwGetFramebufferSize(window, w, h);
        return w[0] == fbW && h[0] == fbH;
    }

    /** The picture into the window, or into the game's frame, which has the window's size. */
    void blit(Replayer r, int targetFb) {
        r.blitTo(targetFb, fbW, fbH);
    }

    private void drawFrame(int targetFb) {
        Instant.input(window);
        if (!Instant.navRender(rep, window)) {
            rep.render(Instant.params());
        }
        blit(rep, targetFb);
    }

    private void abandonOnRenderThread(String why) {
        abandoned = true;
        Instant.abandoned(why);
        try {
            ScheduledFuture<?> ours = (ScheduledFuture<?>) windowTick.get(fml);
            if (ours != null) {
                ours.cancel(false);
            }
            if (rep != null) {
                rep.delete();
                rep = null;
            }
            Method m = DisplayWindow.class.getDeclaredMethod("renderThreadFunc");
            m.setAccessible(true);
            ScheduledFuture<?> back = scheduler.scheduleAtFixedRate(() -> {
                try {
                    m.invoke(fml);
                } catch (Throwable ignored) {
                    // FML logs its own failures
                }
            }, 50, 50, TimeUnit.MILLISECONDS);
            windowTick.set(fml, back);
        } catch (Throwable t) {
            Instant.log("could not give the window back to FML's renderer: " + t);
        }
    }

    private void quitNow() {
        Instant.log("quit clicked on the instant home screen");
        Instant.clearOverrideMarker(); // a deliberate quit, not a failed launch
        GLFW.glfwHideWindow(window);
        Thread t = new Thread(() -> System.exit(0), "antimatter-quit");
        t.setDaemon(true);
        t.start();
        closed = true;
    }

    @Override
    public long setupMinecraftWindow(IntSupplier width, IntSupplier height, Supplier<String> title, LongSupplier monitor) {
        handoff = true;
        try {
            takeover.get(10, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
            // FML's own hand-over waits and reports from here on
        }
        long w = fml.setupMinecraftWindow(width, height, title, monitor);
        handedOff = true;
        Instant.mark("early.handoff");
        return w;
    }

    void pump() {
        if (handedOff && showing() && System.nanoTime() - heard > 8_000_000L) {
            periodicTick();
        }
    }

    /** FML's periodic tick: before the hand-over only events, after it the frames on the game thread. */
    public void periodicTick() {
        if (!handedOff) {
            if (takenOver && !abandoned) {
                if (Platform.get() != Platform.LINUX) { // there only the thread that made the window hears keys and clicks
                    synchronized (POLL) {
                        GLFW.glfwPollEvents();
                        hear();
                        switchIfAsked();
                    }
                }
                return;
            }
            synchronized (POLL) {
                fml.periodicTick();
                switchIfAsked();
            }
            return;
        }
        if (takenOver && !abandoned && !closed && rep != null) {
            // Before the state is noted that is put back below: another size makes the game set up its own picture again.
            GLFW.glfwPollEvents();
            hear();
            switchIfAsked();
            Replayer.Saved saved = new Replayer.Saved(rep.unitsUsed());
            try {
                if (fitToWindow() == null) {
                    throw new IllegalStateException("the window was resized and no vanilla-style title is available");
                }
                drawFrame(0);
                GLFW.glfwSwapBuffers(window);
                if (Instant.quitRequested()) {
                    quitNow();
                }
                return;
            } catch (Throwable t) {
                abandoned = true;
                Instant.abandoned("replay failed: " + t);
            } finally {
                saved.restore();
            }
        }
        if (gaveLoading) { // the game's own frames show it
            GLFW.glfwPollEvents();
            switchIfAsked();
            return;
        }
        LoadingWindow l = waits;
        if (l != null && !closed) {
            GLFW.glfwPollEvents();
            switchIfAsked();
            if (System.nanoTime() < nextFrame + 15_000_000L) { // the game makes itself on this thread
                return;
            }
            Replayer.Saved saved = new Replayer.Saved(0);
            try {
                waitFrame(l);
                return;
            } catch (Throwable t) {
                waits = null;
                Instant.log("the loading screen is FML's from here on: " + t);
            } finally {
                saved.restore();
            }
        }
        fml.periodicTick();
        switchIfAsked();
    }

    // ---------------------------------------------------------------- used by the game side

    boolean showing() {
        return takenOver && !abandoned && !closed && rep != null;
    }

    long windowHandle() {
        return window;
    }

    /** The game took over for good: close FML's window renderer unless its loading overlay already did; ours stays for the proof. */
    void closeFml(boolean close) {
        if (closed) {
            return;
        }
        closed = true;
        if (!close) {
            return;
        }
        try {
            fml.close();
        } catch (Throwable t) {
            Instant.log("closing FML's early window: " + t);
        }
    }

    void releaseReplay() {
        if (rep != null) {
            rep.delete();
            rep = null;
        }
    }

    // ---------------------------------------------------------------- plain delegation

    @Override
    public void updateFramebufferSize(IntConsumer width, IntConsumer height) {
        fml.updateFramebufferSize(width, height);
    }

    @Override
    public boolean positionWindow(Optional<Object> monitor, IntConsumer widthSetter, IntConsumer heightSetter, IntConsumer xSetter, IntConsumer ySetter) {
        int[] g = windowed;
        boolean full = window != 0 && GLFW.glfwGetWindowMonitor(window) != 0;
        if (g != null && (full || System.nanoTime() - leftAt < SETTLE)) {
            g = back();
            // The game's window starts as the early one is (no step in between); when that is fullscreen, this is its size for leaving it.
            Instant.log("window geometry: game window takes the early window " + (full ? "fullscreen" : "as it is") + ", windowed size " + g[2] + "x" + g[3]
                    + " at " + g[0] + "," + g[1]);
            widthSetter.accept(g[2]);
            heightSetter.accept(g[3]);
            xSetter.accept(g[0]);
            ySetter.accept(g[1]);
            return true;
        }
        return fml.positionWindow(monitor, widthSetter, heightSetter, xSetter, ySetter);
    }

    @Override
    public <T> Supplier<T> loadingOverlay(Supplier<?> mc, Supplier<?> ri, Consumer<Optional<Throwable>> ex, boolean fade) {
        return fml.loadingOverlay(mc, ri, ex, fade);
    }

    @Override
    public void updateModuleReads(ModuleLayer layer) {
        fml.updateModuleReads(layer);
    }

    @Override
    public String getGLVersion() {
        return fml.getGLVersion();
    }

    @Override
    public void crash(String message) {
        fml.crash(message);
    }
}
