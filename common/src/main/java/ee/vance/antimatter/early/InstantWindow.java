package ee.vance.antimatter.early;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import org.lwjgl.glfw.Callbacks;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.Platform;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL32C.*;

/** One native window. Input stays with its owner. The drawing thread lends the context back before Minecraft initialises it. */
public final class InstantWindow {
    private static volatile InstantWindow open;
    private final StartFiles files;
    private final Nav nav;
    private final boolean navigation;
    private final boolean themed;
    private final boolean forge;
    private final String version;
    private final float panoramaSpeed;
    private final boolean demo;
    private final String splash;
    private final PackTitle pack;
    private final Thread owner = Thread.currentThread();
    private boolean borrowed, ownerDraw, startFull, polling;
    private long nextPoll, nextDraw, window;
    private int fbW, fbH, winW, winH;
    private double mouseX, mouseY;
    private Thread painter;
    private volatile boolean taking, closed;
    private volatile boolean ready;
    private long last;
    private volatile int frames;
    private NavGui gui;
    private LoadingWindow loading;

    private InstantWindow(Path game, Path packs, Path assets, String index, boolean demo) {
        Instant.log = Log::info;
        Instant.game = game;
        this.files = new StartFiles(game, packs, assets, index, null);
        String loader = AddOnFile.loader();
        this.forge = "Forge".equals(loader);
        this.version = "Minecraft 1.20.1" + ("Fabric".equals(loader) ? "/Fabric" : "")
                + (demo ? " Demo" : " (Modded)");
        this.panoramaSpeed = speed(files.option("panoramaScrollSpeed", "1.0"));
        this.demo = demo;
        this.navigation = Feature.BOOT_INSTANT_NAV.on();
        this.themed = Config.themeGame;
        this.nav = new Nav(new VanillaTitle(files::asset, files::all), game);
        Instant.preferences = nav.opts.snapshot();
        splash = pickSplash(files);
        nav.vt.splash = splash;
        pack = !demo && Feature.BOOT_INSTANT_FANCY.on() ? PackTitle.find(game, nav.vt) : null;
        if (Boolean.parseBoolean(nav.opts.get("onboardAccessibility", "true"))) nav.pushOnboarding();
        if (!"0.0".equals(nav.opts.get("soundCategory_master", "1.0")))
            Instant.sound(nav.vt, nav.opts.get("soundCategory_master", "1.0"), "1.0", nav.opts.get("soundDevice", ""));
    }

    /** Only display dimensions and resource locations are needed. Do not retain the launch arguments. */
    public static void begin(String[] args) {
        if (!Feature.BOOT_INSTANT.on() || Config.safeMode() || open != null) return;
        Path game = Path.of(".").toAbsolutePath().normalize(), assets = null, packs = null;
        String index = "";
        boolean full = false, demo = false;
        int width = 854, height = 480;
        try {
            for (int i = 0; i < args.length; i++) {
                String v = i + 1 < args.length ? args[i + 1] : "";
                switch (args[i]) {
                    case "--gameDir" -> game = Path.of(v).toAbsolutePath().normalize();
                    case "--assetsDir" -> assets = Path.of(v);
                    case "--resourcePackDir" -> packs = Path.of(v);
                    case "--assetIndex" -> index = v;
                    case "--width" -> width = Integer.parseInt(v);
                    case "--height" -> height = Integer.parseInt(v);
                    case "--fullscreen" -> full = true;
                    case "--demo" -> demo = true;
                    case "--quickPlaySingleplayer", "--quickPlayMultiplayer", "--quickPlayRealms", "--server" -> { return; }
                    default -> { }
                }
            }
            InstantWindow e = new InstantWindow(game, packs == null ? game.resolve("resourcepacks") : packs,
                    assets == null ? game.resolve("assets") : assets, index, demo);
            open = e;
            if (Platform.get() == Platform.MACOSX && !onAppKitThread()) {
                Log.info("Instant home: waiting for the game window on the main thread");
                return;
            }
            int w = e.files.number("overrideWidth", 0), h = e.files.number("overrideHeight", 0);
            if (w > 0 && h > 0) { width = w; height = h; }
            e.first(width, height, full || e.files.on("fullscreen", false));
        } catch (Exception | LinkageError failure) {
            Log.warn("Early window unavailable: " + failure.getClass().getSimpleName());
            if (open != null) open.abandon();
        }
    }

    /** An alternate launcher may have started Java off the AppKit thread.
     * Check before GLFW initialization so it can still provide the real window. */
    private static boolean onAppKitThread() {
        try {
            long probe = org.lwjgl.system.macosx.LibSystem.getLibrary().getFunctionAddress("pthread_main_np");
            return probe != 0 && org.lwjgl.system.JNI.invokeI(probe) != 0;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static float speed(String option) {
        try {
            float speed = Float.parseFloat(option);
            if (speed >= 0 && speed <= 1) return speed;
        } catch (NumberFormatException ignored) {}
        return 1;
    }

    private static String pickSplash(StartFiles files) {
        var now = java.time.LocalDate.now();
        int date = now.getMonthValue() * 100 + now.getDayOfMonth();
        if (date == 101) return "Happy new year!";
        if (date == 1224) return "Merry X-mas!";
        if (date == 1031) return "OOoooOOOoooo! Spooky!";
        String words = files.text("minecraft/texts/splashes.txt");
        if (words == null) return "";
        List<String> choices = words.lines().map(String::trim)
                .filter(s -> !s.isEmpty() && s.hashCode() != 125780783).toList();
        if (choices.isEmpty()) return "";
        return choices.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(choices.size()));
    }

    /** Hand the first title to the game without choosing a different splash or restarting the panorama. */
    public static String titleSplash() {
        InstantWindow e = open;
        return e == null || e.closed || e.pack != null || e.frames == 0 ? null : e.splash;
    }

    public static float titleSpin() { return Instant.spin; }

    private void first(int width, int height, boolean full) {
        if (width < 1 || height < 1) return;
        // Hand the loader's own display to the title once. A third-party provider keeps control.
        long display = StartDisplay.take(width, height);
        if (display < 0) return;
        if (display != 0) {
            borrowed = true;
            window = display;
            GL.createCapabilities();
            startFull = full;
        } else {
            if (!glfwInit()) return;
            long primary = glfwGetPrimaryMonitor();
            var mode = primary == 0 ? null : glfwGetVideoMode(primary);
            startFull = full && mode != null;
            int w = startFull ? mode.width() : width, h = startFull ? mode.height() : height;
            long monitor = startFull ? primary : 0;
            glfwDefaultWindowHints();
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
            glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
            glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
            try {
                window = ee.vance.antimatter.client.FullContext.early(() -> glfwCreateWindow(w, h, "Minecraft", monitor, 0));
            } finally {
                glfwDefaultWindowHints();
            }
            if (window == 0) return;
            if (!startFull && mode != null) glfwSetWindowPos(window, (mode.width() - w) / 2, (mode.height() - h) / 2);
        }
        int[] w = {width}, h = {height};
        glfwGetFramebufferSize(window, w, h);
        fbW = w[0]; fbH = h[0];
        glfwGetWindowSize(window, w, h);
        winW = w[0]; winH = h[0];
        double[] x0 = {0}, y0 = {0};
        glfwGetCursorPos(window, x0, y0);
        mouseX = x0[0]; mouseY = y0[0];
        glfwSetWindowSizeCallback(window, (id, x, y) -> { synchronized (this) { winW = x; winH = y; } });
        glfwSetFramebufferSizeCallback(window, (id, x, y) -> { synchronized (this) { fbW = x; fbH = y; } });
        glfwSetCursorPosCallback(window, (id, x, y) -> cursor(x, y));
        glfwSetMouseButtonCallback(window, (id, b, a, mods) -> press(b, a));
        glfwSetKeyCallback(window, (id, k, p, action, mods) -> Instant.navKey(k, action, mods));
        glfwSetCharCallback(window, (id, cp) -> Instant.navChar(cp));
        glfwSetScrollCallback(window, (id, x, y) -> Instant.navScroll(y));
        if (borrowed) {
            pump();
            return;
        }
        ownerDraw = Platform.get() == Platform.MACOSX || Boolean.getBoolean("antimatter.ownerWindow");
        if (ownerDraw) {
            glfwMakeContextCurrent(window);
            GL.createCapabilities();
            glfwSwapInterval(0);
            pump();
        }
        glfwShowWindow(window);
        glfwPollEvents();
        if (ownerDraw) return;
        painter = new Thread(this::paint, "Antimatter Title");
        painter.setDaemon(true);
        painter.start();
    }

    private void paint() {
        WindowState.Saved initial = null;
        try {
            glfwMakeContextCurrent(window);
            GL.createCapabilities();
            initial = new WindowState.Saved(pack == null ? 1 : 16);
            glfwSwapInterval(0);
            long first = System.nanoTime();
            if (LoadingWindow.wanted() && pack == null) {
                loading = new LoadingWindow();
                loading.draw(fbW, fbH);
                glfwSwapBuffers(window);
            }
            while (!taking) {
                long then = System.nanoTime();
                synchronized (this) {
                    if (fbW > 0 && fbH > 0 && winW > 0 && winH > 0) {
                        if (loading != null && then - first < 450_000_000L) loading.draw(fbW, fbH);
                        else draw(0);
                        glfwSwapBuffers(window);
                    }
                }
                java.util.concurrent.locks.LockSupport.parkNanos(Math.max(0L, 16_666_667L - (System.nanoTime() - then)));
            }
        } catch (Exception | LinkageError failure) {
            Log.warn("Early title waits for the game's window: " + failure);
        } finally {
            try {
                if (loading != null) { loading.delete(); loading = null; }
                if (initial != null) initial.restore();
            } finally {
                GL.setCapabilities(null);
                glfwMakeContextCurrent(0);
            }
        }
    }

    /** Between bootstrap stages the thread that owns the display pumps its input. */
    public static void pump() {
        InstantWindow e = open;
        if (e == null || e.window == 0 || e.taking || e.polling || Thread.currentThread() != e.owner) return;
        e.polling = true;
        try {
            glfwPollEvents();
            // Forge can repaint on this thread during bootstrap. Never make its context
            // current on two threads, even while other mods are doing setup work.
            if ((e.borrowed || e.ownerDraw) && !e.closed && System.nanoTime() >= e.nextDraw
                    && glfwGetCurrentContext() == e.window && e.fbW > 0 && e.fbH > 0 && e.winW > 0 && e.winH > 0) {
                e.nextDraw = System.nanoTime() + 16_666_667L;
                picture(0, e.fbW, e.fbH, e.winW, e.winH, e.mouseX, e.mouseY);
                if (!e.closed) glfwSwapBuffers(e.window);
            }
        } finally {
            e.polling = false;
        }
    }

    /** Registration can take much longer than the rest of bootstrap. GLFW events
     * must be polled here on the window owner, even when a worker paints the menu. */
    public static void pulse() {
        InstantWindow e = open;
        if (e == null || e.window == 0 || Thread.currentThread() != e.owner) return;
        long now = System.nanoTime();
        if (now < e.nextPoll) return;
        e.nextPoll = now + 9_000_000L;
        pump();
    }

    public static boolean fullscreen() {
        InstantWindow e = open;
        return e != null && e.window != 0 && e.startFull;
    }

    /** Where GLFW would have made another window, keep this one if it still fits. */
    public static long adopt(int width, int height, CharSequence title, long monitor, long share, LongSupplier original) {
        InstantWindow e = open;
        if (e == null || e.window == 0) return original.getAsLong();
        pump();
        e.stopPainter();
        long id = e.window;
        e.window = 0;
        Callbacks.glfwFreeCallbacks(id);
        if (share != 0 && !e.borrowed) {
            e.releaseObjects(id);
            glfwDestroyWindow(id);
            return original.getAsLong();
        }
        glfwSetWindowTitle(id, title);
        Log.info("Instant home: window handed over after " + e.frames + " pictures");
        return id;
    }

    private void stopPainter() {
        taking = true;
        boolean interrupted = false;
        while (painter != null && painter.isAlive()) {
            java.util.concurrent.locks.LockSupport.unpark(painter);
            try { painter.join(); } catch (InterruptedException ex) { interrupted = true; }
        }
        if (interrupted) Thread.currentThread().interrupt();
        painter = null;
        if (ownerDraw && window != 0 && glfwGetCurrentContext() == window) {
            GL.setCapabilities(null);
            glfwMakeContextCurrent(0);
        }
    }

    private void releaseObjects(long id) {
        glfwMakeContextCurrent(id);
        try {
            GL.createCapabilities();
            delete();
        } finally {
            glfwMakeContextCurrent(0);
            GL.setCapabilities(null);
        }
    }

    private void abandon() {
        stopPainter();
        if (borrowed && window != 0) {
            // Forge has already finished its one-shot hand-off. Keep the handle
            // available for the game even if drawing the title failed.
            closed = true;
            return;
        }
        if (window != 0) {
            Callbacks.glfwFreeCallbacks(window);
            glfwDestroyWindow(window);
            window = 0;
        }
        closed = true;
        open = null;
        files.close();
        Instant.realSoundStarting();
    }

    /** The same menu continues during the first resource load. Later reloads keep their progress screen. */
    public static void picture(int target, int width, int height, int screenW, int screenH, double x, double y) {
        InstantWindow e = open;
        if (e == null || e.closed || width < 1 || height < 1 || screenW < 1 || screenH < 1) return;
        WindowState.Saved state = new WindowState.Saved(e.pack == null ? 1 : 16);
        try {
            synchronized (e) {
                e.fbW = width; e.fbH = height; e.winW = screenW; e.winH = screenH;
                e.cursor(x, y);
                e.draw(target);
            }
        } catch (RuntimeException | LinkageError bad) {
            Log.warn("Early menus closed: " + bad);
            e.closed = true;
        } finally {
            state.restore();
        }
    }

    private void draw(int target) {
        if (gui == null) gui = NavGui.create(nav.vt);
        long now = System.nanoTime();
        if (last != 0 && !Instant.paused) Instant.spin = (Instant.spin + 2 * panoramaSpeed * Math.min(.2f, (now - last) * 1e-9f)) % 360;
        last = now;
        nav.size(fbW, fbH);
        if (nav.active()) {
            nav.render(target, fbW, fbH, winW, winH, mouseX, mouseY, Instant.spin, Instant.bar);
        } else if (pack != null) {
            ready = false;
            if (!pack.draw(target, fbW, fbH, winW, winH, mouseX, mouseY, nav.opts.snapshot())) {
                if (target == 0 && loading != null) loading.draw(fbW, fbH);
                return;
            }
        } else {
            gui.begin(target, fbW, fbH, nav.guiScale(fbW, fbH), themed);
            home();
            gui.end();
        }
        if (frames++ == 0) Log.info("Instant home: first picture");
        ready = nav.active() || pack == null || pack.interactive();
    }

    public static void comparePack(int target, int width, int height, int screenW, int screenH, double x, double y) {
        InstantWindow e = open;
        if (e != null && e.pack != null) e.pack.compare(target, width, height, screenW, screenH, x, y);
    }

    private record Target(String action, String label, int x, int y, int w) {
        boolean hot(double x, double y) { return x >= this.x && x < this.x + w && y >= this.y && y < this.y + 20; }
    }

    private List<Target> buttons() {
        int cx = gui.guiW / 2, y = gui.guiH / 4 + 48;
        return List.of(
                new Target("singleplayer", demo ? "menu.playdemo" : "menu.singleplayer", cx - 100, y, 200),
                new Target("multiplayer", demo ? "menu.resetdemo" : "menu.multiplayer", cx - 100, y + 24, 200),
                new Target("online", "menu.online", forge ? cx + 2 : cx - 100, y + 48, forge ? 98 : 200),
                new Target("language", "icon/language", cx - 124, y + 84, 20),
                new Target("options", "menu.options", cx - 100, y + 84, 98),
                new Target("quit", "menu.quit", cx + 2, y + 84, 98),
                new Target("accessibility", "icon/accessibility", cx + 104, y + 84, 20),
                new Target("mods", "fml.menu.mods", cx - 100, y + 48, 98));
    }

    private void home() {
        int w = gui.guiW, h = gui.guiH;
        double mx = mouseX * w / winW, my = mouseY * h / winH;
        gui.background(-Instant.spin, 0);
        gui.blitTex("textures/gui/title/minecraft.png", w / 2 - 128, 30, 0, 0, 256, 44, 256, 64, -1);
        gui.blitTex("textures/gui/title/edition.png", w / 2 - 64, 67, 0, 0, 128, 14, 128, 16, -1);
        if (themed) {
            Glow.frame((float)mx, (float)my, true);
            Glow.room(gui.light, w, h);
        }
        for (Target b : buttons()) {
            if (!forge && b.action.equals("mods")) continue;
            boolean hot = b.hot(mx, my);
            if (b.label.startsWith("icon/")) {
                gui.sprite(b.label + (hot ? "_highlighted" : ""), b.x, b.y, b.w, 20);
            } else {
                String text = nav.vt.tr(b.label, b.action.equals("mods") ? "Mods" : b.label);
                if (themed) Glow.button(gui.light, titleStates.computeIfAbsent(b.action, k -> new Glow.State()), b.x, b.y, b.w, 20, text, true, hot);
                else {
                    gui.sprite(hot ? "widget/button_highlighted" : "widget/button", b.x, b.y, b.w, 20);
                    gui.centered(text, b.x + b.w / 2, b.y + 6, -1);
                }
            }
        }
        if (!splash.isEmpty() && !"true".equals(nav.opts.get("hideSplashTexts","false"))) gui.splash(splash, w);
        gui.text(version, 2, h - 10, -1, true);
        String copyright = nav.vt.tr("title.credits", "Copyright Mojang AB. Do not distribute!");
        gui.text(copyright, w - gui.width(copyright) - 2, h - 10, -1, true);
    }

    private final Map<String, Glow.State> titleStates = new java.util.HashMap<>();

    private synchronized void cursor(double x, double y) {
        mouseX = x; mouseY = y;
        if (nav.active()) nav.cursor(x, y, winW, winH);
    }

    private synchronized boolean press(int button, int action) {
        if (closed || !ready || winW < 1 || winH < 1) return false;
        if (nav.active()) {
            nav.button(button, action == GLFW_PRESS);
            return true;
        }
        if (button != 0 || action != GLFW_PRESS) return false;
        if (pack != null) {
            Scene.Widget w = pack.button(mouseX, mouseY);
            if (w == null) return false;
            Instant.click();
            String key = Nav.action(w, nav.vt);
            if (key != null && navigation && nav.openFromTitle(key)) return true;
            nav.queue("click", null, null, w.label, w.label);
            return true;
        }
        for (Target b : buttons()) {
            if (!forge && b.action.equals("mods")) continue;
            if (!b.hot(mouseX * gui.guiW / winW, mouseY * gui.guiH / winH)) continue;
            Instant.click();
            if (navigation && !demo && nav.openFromTitle(b.action)) return true;
            nav.queue("click", null, null, b.label, nav.vt.tr(b.label));
            return true;
        }
        return false;
    }

    public static boolean press(double x, double y, int button, int action) {
        InstantWindow e = open;
        if (e == null) return false;
        e.cursor(x, y);
        return e.press(button, action);
    }

    static Nav menus() { return open == null || open.closed ? null : open.nav; }
    public static boolean showing() { return open != null && !open.closed; }
    public static boolean started() { return open != null; }
    public static int frames() { return open == null ? 0 : open.frames; }
    public static void progress(float p) { Instant.bar = Math.min(1, Math.max(Instant.bar, p)); }
    public static boolean finishedWelcome() { return open != null && open.nav.onboardingFinished; }

    private void delete() {
        if (pack != null) pack.delete();
        nav.delete();
        if (gui != null) {
            gui.delete();
            gui = null;
        }
    }

    public static void done() {
        InstantWindow e = open;
        if (e == null) return;
        open = null;
        e.closed = true;
        e.stopPainter();
        WindowState.Saved state = new WindowState.Saved(e.pack == null ? 1 : 16);
        try {
            e.delete();
        } finally {
            state.restore();
            Instant.realSoundStarting();
            e.files.close();
            Instant.preferences = Map.of();
            Instant.WISHES.clear();
        }
    }
}
