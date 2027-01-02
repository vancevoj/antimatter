package rip.antimatter.early;

import rip.antimatter.core.*;
import java.nio.file.Path;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

/** One menu, with exclusive ownership of the display passed from startup to the client. */
public final class Instant {
    static final String SETTINGS_BUTTON = "Advanced", SCREENS_HEADER = "screens\t4";
    static final String VERSION = "1.12.2";
    private static volatile Nav nav;
    private static volatile float progress;
    private static volatile boolean running, stopped, quit, ready, started;
    private static volatile Thread window, owner;
    private static long nextPaint;
    private static boolean painting;
    private static volatile long start;
    private static long paused, firstPicture;
    private static String queued;
    private static String note;
    private static GlowLoading loading;
    private static boolean forge, custom, title, welcome;
    private static int button = -1;
    private static volatile long clicked;
    static boolean usingMenu() {
        long now=System.nanoTime();
        return !ready && clicked!=0 && now-clicked<1000000000L && now-start<15000000000L;
    }
    private static final Glow.State[] states = {new Glow.State(), new Glow.State(), new Glow.State(),
            new Glow.State(), new Glow.State(), new Glow.State(), new Glow.State()};

    private Instant() {}

    private static NavOptions earlyOptions;

    public static void start(boolean loader, int width, int height, boolean full) {
        if (started || Boolean.getBoolean("antimatter.safe") || !Feature.group("menu")) return;
        started = true;
        rip.antimatter.probe.Timeline.mark("Early menu");
        forge = loader;
        custom = !"minecraft".equals(Config.text("loading.screen", "antimatter"));
        if (!custom) return;
        title = Feature.INSTANT.on() && Feature.BOOT_SPLIT.on();
        welcome = title && Feature.INSTANT_NAV.on() && !java.nio.file.Files.isRegularFile(gameDir().resolve("options.txt"))
                && !java.nio.file.Files.isRegularFile(gameDir().resolve("config/defaultoptions/options.txt"));
        start = System.nanoTime();
        // Decode the first click while the display opens. The menu gets the
        // same options object so moving its volume slider takes effect immediately.
        if (title) {
            earlyOptions = NavOptions.load(gameDir());
            EarlyClick.start(earlyOptions);
        }
        loading = new GlowLoading();
        InstantWindow home = new InstantWindow(width, height, full);
        if (GraphicsContext.keepOwner()) {
            // The standalone client makes its first UUID in the Minecraft constructor.
            // Some Java 8 runtimes take seconds on that first call. Start the same JDK
            // service in parallel with window creation and keep processing input.
            Thread firstId = null;
            if (!loader && title) {
                firstId = new Thread(java.util.UUID::randomUUID, "Antimatter client startup");
                firstId.setDaemon(true);
                firstId.start();
            }
            home.open(true);
            while (firstId != null && firstId.isAlive() && pump()) {
                try {
                    firstId.join(8);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return;
        }
        window = new Thread(home, "Antimatter early title");
        window.setDaemon(true);
        window.start();
    }

    static Path gameDir() {
        Path dir = Config.directory().toAbsolutePath().normalize();
        return dir.getParent() == null ? dir : dir.getParent();
    }

    static Path dir() { return gameDir().resolve("antimatter").resolve("early-" + VERSION); }

    static String modStem(String jar) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+?)[-_+]v?\\d").matcher(jar);
        return m.find() ? m.group(1) : jar.endsWith(".jar") ? jar.substring(0, jar.length() - 4) : jar;
    }

    static void log(String text) {
        if (Boolean.getBoolean("antimatter.menuTrace")) Log.info(text);
    }

    static void navNote(String value) { note = value; }
    static void pausePanorama(boolean pause) {
        if (pause && paused == 0) paused = System.nanoTime();
        if (!pause && paused != 0) {
            start += System.nanoTime() - paused;
            paused = 0;
        }
    }
    static float spin() { return ((paused == 0 ? System.nanoTime() : paused) - start) * 2e-9f; }
    static float bar() { return progress; }
    static volatile Runnable gameClick;

    static void click() {
        clicked = System.nanoTime();
        Runnable live = gameClick;
        try {
            if (live == null) EarlyClick.play();
            else live.run();
        } catch (RuntimeException | LinkageError unavailable) {
            // A missing sound device must never lose a menu action.
        }
    }

    static boolean stopped() { return stopped || ready; }
    static void opened() { running = true; }
    static void failed() { running = false; }
    public static boolean loader() { return forge; }
    static boolean forge() { return forge; }
    static boolean custom() { return custom; }

    static void keepOwner() {
        nextPaint = System.nanoTime() + 16000000L;
        owner = Thread.currentThread();
        log("The game thread owns the early display");
    }

    /** Called between startup classes. Loading a menu resource can itself load another class. */
    public static boolean pump() {
        Thread first = owner;
        if (first == null || stopped()) return false;
        if (Thread.currentThread() != first || painting) return true;
        long now = System.nanoTime();
        if (now < nextPaint) return true;
        nextPaint = now + 16000000L;
        painting = true;
        try {
            return pulse(progress);
        } finally {
            painting = false;
        }
    }

    /** No two threads ever create or update the same display. */
    public static void acquire() {
        if (owner == Thread.currentThread()) {
            pump();
            owner = null;
            stopped = true;
            if (reuse()) {
                Display.processMessages();
                pendingInput();
                progress = Math.max(.16f, progress);
            }
            return;
        }
        owner = null;
        stopped = true;
        Thread first = window;
        if (first == null) return;
        boolean interrupted = false;
        while (first.isAlive()) {
            try { first.join(); }
            catch (InterruptedException done) { interrupted = true; }
        }
        window = null;
        if (interrupted) Thread.currentThread().interrupt();
        if (running && Display.isCreated()) {
            try {
                Display.makeCurrent();
                pendingInput();
                progress = Math.max(.16f, progress);
            } catch (Exception lost) {
                Log.warn("Could not take over the startup display: " + lost);
                running = false;
                Display.destroy();
            }
        }
    }

    /** Consume the last events before LWJGL recreates its mouse or Minecraft clears both input queues. */
    public static void pendingInput() {
        Nav n = nav;
        if (ready || n == null || !title || !custom || !Display.isCreated()) return;
        try {
            if (!Display.isCurrent()) return;
            int w = Math.max(1, Display.getWidth()), h = Math.max(1, Display.getHeight());
            int k = n.guiScale(w, h);
            if (pack != null && !n.active()) k = pack.scale(w, h, k);
            input(n, w, h, (w + k - 1) / k, (h + k - 1) / k);
        } catch (org.lwjgl.LWJGLException lost) {
            log("Startup input: " + lost);
        }
    }

    public static boolean reuse() { return running && Display.isCreated(); }

    public static void progress(float value) { progress = Math.max(value, progress); }

    /** Forge calls here on the thread that already owns the startup display. */
    public static void splash() {
        if (ready || !custom) return;
        try {
            picture(true);
        } catch (RuntimeException | LinkageError error) {
            custom = false;
            Log.warn("Keeping the game loading screen: " + error);
        }
    }

    /** The vanilla splash point, or one more completed step while rebuilding resources. */
    public static boolean pulse(float value) {
        progress(value);
        if (!custom || ready || !Display.isCreated()) return false;
        try {
            if (!Display.isCurrent()) return false;
            splash();
            if (custom) Display.update();
            return custom;
        } catch (Exception | LinkageError error) {
            custom = false;
            Log.warn("Startup drawing stopped: " + error);
            return false;
        }
    }

    private static FancyTitle pack;
    static ButtonLayout titleLayout, optionLayout;
    static boolean title() { return title; }
    static String pressed() { return button < 0 ? null : action(button); }

    private static Nav menu() {
        if (nav == null) {
            nav = new Nav(new VanillaTitle(), gameDir(), earlyOptions);
            earlyOptions = null;
            if (welcome) nav.pushOnboarding();
            pack = title ? FancyTitle.load() : null;
            if (pack != null && !pack.supported) {
                title = false;
                EarlyClick.stop();
            }
            if (title) {
                if (pack == null) titleLayout = ButtonLayout.load(true);
                optionLayout = ButtonLayout.load(false);
            }
        }
        return nav;
    }

    static void picture(boolean acceptInput) {
        Nav n = menu();
        int w = Math.max(1, Display.getWidth()), h = Math.max(1, Display.getHeight());
        int k = n.guiScale(w, h);
        if (pack != null && !n.active()) k = pack.scale(w, h, k);
        int gw = (w + k - 1) / k, gh = (h + k - 1) / k;
        if (pack != null) pack.place(gw, gh);
        n.size(w, h);
        if (n.gui == null) n.gui = NavGui.create(n.vt);
        NavGui g = n.gui;
        if (acceptInput && title) input(n, w, h, gw, gh);
        if (Display.isCloseRequested()) quit = true;
        if (firstPicture == 0) firstPicture = System.nanoTime();
        float elapsed = (System.nanoTime() - firstPicture) * 1e-9f;
        int x = Mouse.isCreated() ? Mouse.getX() : -1, y = Mouse.isCreated() ? h - 1 - Mouse.getY() : -1;
        if (n.active()) {
            n.render(0, w, h, w, h, x, y, spin(), progress);
            return;
        }
        g.begin(0, w, h, k, false);
        try {
            if (!title || elapsed < (Feature.UI_SNAPPY.on() ? .12f : .5f) && button < 0 && queued == null) {
                g.fill(0, 0, gw, gh, 0xff000000);
                loading.draw(g, gw, gh, progress, 1, false);
            } else {
                drawTitle(g, gw, gh, x * gw / w, y * gh / h);
            }
        } finally {
            g.end();
        }
    }

    private static void input(Nav n, int w, int h, int gw, int gh) {
        if (Mouse.isCreated()) {
            while (Mouse.next()) {
                int x = Mouse.getEventX(), y = h - 1 - Mouse.getEventY();
                n.cursor(x, y, w, h);
                int b = Mouse.getEventButton();
                int scroll = Mouse.getEventDWheel();
                if (n.active()) {
                    if (scroll != 0) n.scroll(Math.signum(scroll));
                    if (b >= 0) n.button(b, Mouse.getEventButtonState());
                } else if (b == 0 && Mouse.getEventButtonState()) {
                    int i = hit(gw, gh, x * gw / w, y * gh / h);
                    if (i < 0) continue;
                    if (titleLayout != null) titleLayout.pointer(i, gw, gh, x * gw / w, y * gh / h);
                    button = i;
                    click();
                    String action = action(i);
                    if (action.equals("quit")) quit = true;
                    else if (Feature.INSTANT_NAV.on() && n.openFromTitle(action)) queued = null;
                    else queued = action;
                }
            }
        }
        if (Keyboard.isCreated()) {
            while (Keyboard.next()) {
                if (!Keyboard.getEventKeyState()) continue;
                int key = code(Keyboard.getEventKey());
                if (key == 256 && queued != null) { queued = null; button = -1; }
                else n.key(key, 0);
                char c = Keyboard.getEventCharacter();
                if (c >= 32 && c != 127) n.chr(c);
            }
        }
    }

    public static int code(int key) {
        switch (key) {
            case Keyboard.KEY_ESCAPE: return 256;
            case Keyboard.KEY_RETURN: return 257;
            case Keyboard.KEY_TAB: return 258;
            case Keyboard.KEY_BACK: return 259;
            case Keyboard.KEY_V: return 86;
            case Keyboard.KEY_DELETE: return 261;
            case Keyboard.KEY_RIGHT: return 262;
            case Keyboard.KEY_LEFT: return 263;
            case Keyboard.KEY_DOWN: return 264;
            case Keyboard.KEY_UP: return 265;
            case Keyboard.KEY_HOME: return 268;
            case Keyboard.KEY_END: return 269;
            case Keyboard.KEY_NUMPADENTER: return 335;
            default: return key;
        }
    }

    private static String action(int i) {
        if (titleLayout != null) return titleLayout.items.get(i).key;
        switch (i) {
            case 0: return "singleplayer";
            case 1: return "multiplayer";
            case 2: return "realms";
            case 3: return "options";
            case 4: return "quit";
            case 5: return "language";
            case 7: return "accessibility";
            default: return "mods";
        }
    }

    static int left(int i, int w) {
        return w / 2 + (i == 4 || i == 2 && forge ? 2 : i == 5 ? -124 : -100);
    }
    static int top(int i, int h) {
        return h / 4 + 48 + (i == 6 ? 48 : i < 3 ? i * 24 : 84);
    }
    static int width(int i) {
        return i == 5 ? 20 : i < 2 || i == 2 && !forge ? 200 : 98;
    }
    private static int hit(int w, int h, int mx, int my) {
        if (titleLayout != null) return titleLayout.hit(w, h, mx, my);
        if (pack != null) return pack.hit(mx, my);
        for (int i = 0; i < (forge ? 7 : 6); i++) {
            int x = left(i, w), y = top(i, h);
            if (mx >= x && mx < x + width(i) && my >= y && my < y + 20) return i;
        }
        return -1;
    }

    private static void drawTitle(NavGui g, int w, int h, int mx, int my) {
        if (pack == null || !pack.background(g)) {
            g.panorama(spin());
            g.blur(12, false);
            g.quad(0, 0, w, h, 0x80ffffff, 0x80ffffff, 0x00ffffff, 0x00ffffff);
            g.quad(0, 0, w, h, 0, 0, 0x80000000, 0x80000000);
        }
        boolean themed = Boolean.parseBoolean(nav.videoEdits.getOrDefault("theme.game", Config.text("theme.game", "false")));
        if (themed) Glow.room(g, w, h);
        if (pack == null || pack.logo) {
            g.blitTex("textures/gui/title/minecraft.png", w / 2 - 137, 30, 0, 0, 155, 44, 256, 256, -1);
            g.blitTex("textures/gui/title/minecraft.png", w / 2 + 18, 30, 0, 45, 155, 44, 256, 256, -1);
            g.blitTex("textures/gui/title/edition.png", w / 2 - 49, 67, 0, 0, 98, 14, 128, 16, -1);
        }
        if (pack == null) {
            g.splash(g.vt.splash(), w);
            String credits = "Copyright Mojang AB. Do not distribute!";
            g.text(credits, w - g.width(credits) - 2, h - 10, -1, true);
        }
        int over = hit(w, h, mx, my);
        Glow.frame(mx, my, true);
        String[] names = {"menu.singleplayer", "menu.multiplayer", "menu.online", "menu.options", "menu.quit", "", "Mods"};
        if (pack != null) {
            for (FancyTitle.Item item : pack.entries) item.draw(g, names, over, queued != null ? button : -1);
        } else if (titleLayout != null) {
            titleLayout.draw(g, w, h, over, queued != null ? button : -1, themed);
        } else for (int i = 0; i < (forge ? 7 : 6); i++) {
            boolean hover = i == over;
            int x = left(i, w), y = top(i, h), size = width(i);
            String text = i == 2 && forge ? "Realms" : g.vt.tr(names[i]);
            if (themed && i != 5) Glow.button(g, states[i], x, y, size, 20, text, true, hover);
            else if (i == 5) g.blitTex("textures/gui/widgets.png", x, y, 0, hover ? 126 : 106, 20, 20, 256, 256, -1);
            else {
                g.sprite(hover ? "widget/button_highlighted" : "widget/button", x, y, size, 20);
                g.centered(text, x + size / 2, y + 6, hover ? 0xffffffA0 : -1);
            }
            if (queued != null && i == button) Nav.queuedMarker(g, x, y, size, 20);
        }
        if (pack == null || pack.version) g.text("Minecraft " + VERSION, 2, h - 10, -1, true);
        float band = Nav.halfBand(g.scale);
        g.quad(0, h - band, progress * w, h, -1, -1, -1, -1);
    }

    static Nav take() {
        pendingInput();
        ready = true;
        EarlyClick.stop();
        earlyOptions = null;
        ClassWarmup.join();
        progress = 1;
        Nav result = nav;
        nav = null;
        pack = null;
        if (result != null) {
            result.delete();
            result.gui = null;
            result.vt.live = true;
            if (queued != null && !result.openFromTitle(queued)) result.queuedAction = queued;
            if (note != null) log("startup hand-over: " + note);
        }
        return result;
    }

    static boolean quit() { return quit; }
}
