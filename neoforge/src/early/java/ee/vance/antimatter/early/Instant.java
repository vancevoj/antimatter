package ee.vance.antimatter.early;

import net.neoforged.fml.loading.FMLPaths;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Instant home screen: state shared by the early window (service layer, before any mod exists) and the mod (game
 * layer). The early side shows the recorded home screen from the first frames of the window; the mod side keeps
 * showing it over the loading screen, hands over to the real title screen, proves the hand-over pixel for pixel and
 * records the scene for the next launch.
 */
public final class Instant {
    /** The early menu queues this key and the live widget accepts it at hand-over. */
    public static final String SETTINGS_BUTTON = "Advanced";
    public static final String SCREENS_HEADER = "screens\t4";
    /** Default for {@code boot.instantHome}; the mod's feature line uses the same constant. */
    public static final boolean DEFAULT_ON = true;
    public static final String KEY = "boot.instantHome";
    /** Real menus in the early window (Options, Singleplayer, Multiplayer); off: the picture with queued clicks. */
    public static final String NAV_KEY = "boot.instantNav";
    public static final boolean NAV_DEFAULT_ON = true;
    private static boolean navSetting = NAV_DEFAULT_ON;
    private static volatile Nav nav;

    private static final Logger LOG = LoggerFactory.getLogger("Antimatter/Instant");
    private static final long JVM_START_MS = jvmStart();
    private static final long NANO0 = System.nanoTime();
    private static final long MS0 = System.currentTimeMillis();

    static volatile boolean selected;
    static volatile boolean controlOverridden;
    static volatile InstantWindow window;
    private static boolean enabledSetting = DEFAULT_ON;
    private static Path dir;
    private static final Map<String, String> ARGS = new HashMap<>();
    private static final Map<String, String> OPTIONS = new HashMap<>();
    private static String fingerprint = "";
    private static CompletableFuture<Scene> preload;

    private static volatile Replayer replayer;
    private static volatile String state = "no recording yet";
    private static volatile int hover = -1, queued = -1;
    private static volatile boolean quit;
    /** After loading: the recording stays on top until the real title screen draws the same frame. */
    private static volatile boolean covering;
    private static long showNanos;
    private static int splashChoice = -1;
    private static float barShown;
    private static float spinOffset;

    private Instant() {
    }

    // ---------------------------------------------------------------- start

    static void boot(String[] arguments) {
        mark("early.bootstrap");
        for (int i = 0; i + 1 < arguments.length; i++) {
            if (arguments[i].startsWith("--")) {
                ARGS.putIfAbsent(arguments[i].substring(2), arguments[i + 1]);
            }
        }
        Path game = FMLPaths.GAMEDIR.get();
        dir = game.resolve(".antimatter").resolve("instant");
        Timeline.load(dir);
        enabledSetting = readSetting(game, KEY, DEFAULT_ON);
        navSetting = readSetting(game, NAV_KEY, NAV_DEFAULT_ON);
        fancySetting = enabledSetting && readSetting(game, FancyTitle.KEY, FancyTitle.DEFAULT_ON);
        readOptions(game.resolve("options.txt"));
        if (enabledSetting) {
            long t0 = System.nanoTime();
            try {
                menuMods = MenuMods.detect(FMLPaths.MODSDIR.get(), dir);
            } catch (Throwable t) {
                menuMods = "unknown (scan failed: " + t + ")";
            }
            log(String.format(Locale.ROOT, "menu mods: %s (%.0f ms)", menuMods == null ? "none" : menuMods, (System.nanoTime() - t0) / 1e6));
            try {
                installFancy(game);
            } catch (Throwable t) {
                fancyAllowed = false;
                fancyWhy = "FancyMenu check failed: " + t;
                log(fancyWhy);
            }
        }
    }

    // ---------------------------------------------------------------- FancyMenu title (boot.instantFancy)

    private static boolean fancySetting = FancyTitle.DEFAULT_ON;
    /** The pack's FancyMenu title and loading layouts, read with the game's own title assets; null when none or off. */
    private static volatile FancyTitle fancy;
    /** The early FancyMenu render may be shown this launch (its last check passed, or it has nothing it cannot draw). */
    private static volatile boolean fancyAllowed;
    private static volatile String fancyWhy = "";
    private static String fancyFingerprint = "";
    private static volatile boolean fancyCheckDone;
    /** A verdict exists for this exact pack; the check then runs again only when the render was shown (to confirm it). */
    private static boolean fancyVerdictKnown;
    private static volatile boolean fancyShown;
    private static boolean fancyLogged;
    /**
     * The pack's Drippy loading screen may be shown early instead (when the title may not): it is the pack's own
     * loading window, drawn from the first frames instead of when the game's window opens. Same rule, own verdict.
     */
    private static volatile boolean loadingAllowed;
    private static volatile String loadingWhy = "";
    private static boolean loadingVerdictKnown;
    private static volatile boolean loadingShown, loadingCheckDone;
    private static long overlaySeen;

    /**
     * With FancyMenu in the pack: decides whether the early window may show the FancyMenu render this launch (only when it is faithfully the pack's own title) and plugs it in as {@link #customTitleSource}. Allowed when
     * the last check against the real title passed for exactly this pack (layouts, assets, mods, packs, options), or,
     * before any check, when every visible part of the layout is one the render draws and no other mod changes the
     * title. The check itself runs at the real title of every launch that has FancyMenu ({@link #fancyCheck}).
     */
    private static void installFancy(Path game) {
        String mm = menuMods;
        if (mm == null || !mm.contains("FancyMenu")) {
            return;
        }
        if (!fancySetting) {
            fancyWhy = FancyTitle.KEY + " is off";
            log("early FancyMenu title not shown: " + fancyWhy);
            return;
        }
        List<String> cannot = new ArrayList<>(FancyTitle.analyze(game, ARGS.getOrDefault("uuid", "")));
        for (String part : mm.split(", ")) {
            if (!part.startsWith("FancyMenu") && !part.startsWith("Drippy Loading Screen")) {
                cannot.add(part.contains(" more") ? "more menu mods" : part);
            }
        }
        fancyFingerprint = CustomMenus.fingerprint(fingerprint(), game);
        CustomMenus.Verdict v = CustomMenus.read(dir);
        if (v != null && v.fingerprint().equals(fancyFingerprint)) {
            fancyVerdictKnown = true;
            fancyAllowed = v.pass();
            fancyWhy = (v.pass() ? "passed" : "failed") + " its last check against the real title (" + v.summary() + ")";
        } else if (cannot.isEmpty()) {
            fancyAllowed = true;
            fancyWhy = "every element is one the early render draws (checked against the real title this launch)";
        } else {
            fancyAllowed = false;
            fancyWhy = "not checked against the real title yet, and the early render does not draw: " + String.join("; ", cannot);
        }
        List<String> cannotLoad = new ArrayList<>(FancyTitle.analyzeLoading(game));
        for (String part : mm.split(", ")) {
            if (part.contains("LoadingOverlay") || part.contains(" more")) {
                cannotLoad.add(part.contains(" more") ? "more menu mods" : part);
            }
        }
        CustomMenus.Verdict lv = CustomMenus.read(dir, CustomMenus.LOADING);
        if (lv != null && lv.fingerprint().equals(fancyFingerprint)) {
            loadingVerdictKnown = true;
            loadingAllowed = lv.pass();
            loadingWhy = (lv.pass() ? "passed" : "failed") + " its last check against the real loading screen (" + lv.summary() + ")";
        } else if (cannotLoad.isEmpty()) {
            loadingAllowed = true;
            loadingWhy = "every element is one the early render draws (checked against the real loading screen this launch)";
        } else {
            loadingAllowed = false;
            loadingWhy = "not checked yet, and: " + String.join("; ", cannotLoad);
        }
        if (fancyAllowed || loadingAllowed) {
            customTitleSource = Instant::fancySource;
        }
        log("early FancyMenu title " + (fancyAllowed ? "allowed" : "not shown") + ": " + fancyWhy);
        if (!fancyAllowed) {
            log("early Drippy loading screen " + (loadingAllowed ? "shown instead" : "not shown") + ": " + loadingWhy);
        }
    }

    /** {@link #customTitleSource} for FancyMenu packs. */
    private static Scene fancySource(int fbW, int fbH, int winW, int winH, Map<String, String> options) {
        FancyTitle f = fancy;
        if (f == null) {
            return null;
        }
        boolean loadingScreen = !fancyAllowed;
        Scene s = loadingScreen ? f.loading(fbW, fbH, winW, winH, options) : f.build(fbW, fbH, winW, winH, options);
        fancyShown |= s != null && !loadingScreen;
        loadingShown |= s != null && loadingScreen;
        if (s != null && !fancyLogged) {
            fancyLogged = true;
            log("early screen: the pack's " + (loadingScreen ? "Drippy loading screen" : "FancyMenu title") + " (" + s.fancy + "), "
                    + s.widgets.size() + " buttons, GUI scale " + String.format(Locale.ROOT, "%.3f", s.guiScale));
        }
        return s;
    }

    /** Which arm model recorded texture coordinates belong to (true slim, false wide), or null when not a player model. */
    public static Boolean slimFromUv(float[] uv) {
        return FancyPlayer.slimFromUv(uv);
    }

    /** Visible FancyMenu player model elements of the title layout, whose skin the check learns from the real title. */
    public static List<String> fancyPlayerElements() {
        FancyTitle f = fancy;
        return f == null ? List.of() : f.playerElements();
    }

    /**
     * The skin a real player model element drew (64 x 64 RGBA) and its arm model, learned from a capture of the real
     * title. A changed skin drops this pack's title verdict (the next check decides again).
     */
    public static void learnPlayerSkin(String elementId, byte[] rgba, boolean slim, float[] light0, float[] light1) {
        FancyTitle f = fancy;
        if (f == null) {
            return;
        }
        if (f.learnSkin(elementId, rgba, slim, light0, light1)) {
            log("player model skin learned for the early title (" + (slim ? "slim" : "wide") + " arms)");
            if (fancyVerdictKnown) {
                try {
                    Files.deleteIfExists(dir.resolve(CustomMenus.TITLE));
                } catch (IOException ignored) {
                    // the next check rewrites it
                }
                fancyVerdictKnown = false;
            }
        }
    }

    /** True when the early window may show the FancyMenu render this launch; {@link #fancyWhy()} says why or why not. */
    public static boolean fancyAllowed() {
        return fancyAllowed;
    }

    public static String fancyWhy() {
        return fancyWhy;
    }

    public static boolean loadingAllowed() {
        return loadingAllowed;
    }

    public static String loadingWhy() {
        return loadingWhy;
    }

    /**
     * The loading screen's check, right after the real loading overlay drew a frame (Drippy's layout on it), before the
     * early render covers it: the render for this window is drawn offscreen and compared, the bar left out (the real one
     * shows the reload's progress). Runs once, 1.5 s after the overlay appeared, when this pack has no loading verdict
     * or the early loading screen was shown. Returns the result once done, else null.
     */
    public static String loadingCheck(int gameFramebuffer, int fbW, int fbH, int winW, int winH) {
        FancyTitle f = fancy;
        if (f == null || loadingCheckDone || fancyFingerprint.isEmpty() || (loadingVerdictKnown && !loadingShown) || f.loading.isEmpty()) {
            return null;
        }
        long now = System.nanoTime();
        if (overlaySeen == 0) {
            overlaySeen = now;
        }
        // Drippy lays its elements out over the overlay's first second (the large test modpack at 0.5 s: logo at another scale), and
        // without the early window the overlay is up for about two seconds.
        if (now - overlaySeen < 1_500_000_000L) {
            return null;
        }
        loadingCheckDone = true;
        Scene s = f.loading(fbW, fbH, winW, winH, OPTIONS);
        if (s == null) {
            CustomMenus.write(dir, CustomMenus.LOADING, new CustomMenus.Verdict(fancyFingerprint, false, "the layout could not be drawn"));
            return "the loading layout could not be drawn: fail";
        }
        Replayer.Saved saved = new Replayer.Saved(16);
        Replayer r = new Replayer(s);
        try {
            ByteBuffer game = Replayer.readPixels(gameFramebuffer, fbW, fbH);
            r.init();
            Replayer.Params p = new Replayer.Params();
            r.render(p);
            ByteBuffer ours = Replayer.readPixels(r.framebuffer0(), fbW, fbH);
            List<int[]> masks = new ArrayList<>();
            List<int[]> gui = new ArrayList<>(s.animated);
            if (s.loadBar != null) {
                gui.add(s.loadBar);
            }
            for (int[] a : gui) {
                masks.add(new int[]{(int) Math.floor(a[0] * s.guiScale) - 2, (int) Math.floor(a[1] * s.guiScale) - 2,
                        (int) Math.ceil(a[2] * s.guiScale) + 2, (int) Math.ceil(a[3] * s.guiScale) + 2});
            }
            CustomMenus.Check c = CustomMenus.compare(game, ours, fbW, fbH, 0, masks);
            if (!c.pass()) {
                writeCheckImages(game, ours, fbW, fbH, "loading");
            }
            String summary = c.summary() + ", " + fbW + "x" + fbH;
            CustomMenus.write(dir, CustomMenus.LOADING, new CustomMenus.Verdict(fancyFingerprint, c.pass(), summary));
            return (c.pass() ? "pass" : "fail") + ": " + summary + (c.pass() ? "" : " (images in .antimatter/instant/fancy-loading-*.png)");
        } catch (Throwable t) {
            return "check failed to run: " + t;
        } finally {
            r.delete();
            saved.restore();
        }
    }

    /**
     * Mods that change the title or loading screen (null: none). With any of them the early window never shows the
     * vanilla-style title: only that pack's own title, as a recording of the real one or a faithful
     * render of its layout ({@link #customTitleSource}), else the pack's own loading window until its menu is up.
     */
    private static volatile String menuMods;

    public static String menuMods() {
        return menuMods;
    }

    /**
     * A renderer of the pack's custom title for a first launch (FancyTitle plugs its FancyMenu layout render in here):
     * given the framebuffer and window size it returns a Scene of the pack's own title, or null when it cannot
     * draw this pack's title faithfully. Its widgets carry {@link Scene.Widget#action} so the early menus work from it.
     */
    public interface TitleSource {
        Scene build(int fbW, int fbH, int winW, int winH, Map<String, String> options);
    }

    public static volatile TitleSource customTitleSource;

    static Scene customTitle(int fbW, int fbH, int winW, int winH) {
        TitleSource src = customTitleSource;
        if (src == null || menuMods == null) {
            return null;
        }
        try {
            Scene sc = src.build(fbW, fbH, winW, winH, OPTIONS);
            if (sc != null) {
                noteShown(false, true);
            }
            return sc;
        } catch (Throwable t) {
            log("custom title render failed: " + t);
            return null;
        }
    }

    private static boolean readSetting(Path game, String key, boolean def) {
        if (Boolean.getBoolean("antimatter.safe") || "true".equalsIgnoreCase(System.getenv("ANTIMATTER_SAFE"))) {
            return false;
        }
        String v = System.getProperty("antimatter." + key);
        String set = System.getProperty("antimatter.set", "");
        for (String kv : set.split(",")) {
            int eq = kv.indexOf('=');
            if (eq > 0 && kv.substring(0, eq).trim().equals(key)) {
                v = kv.substring(eq + 1).trim();
            }
        }
        if (v == null) {
            Path cfg = game.resolve("config").resolve("antimatter.properties");
            if (Files.isRegularFile(cfg)) {
                Properties p = new Properties();
                try (var r = Files.newBufferedReader(cfg)) {
                    p.load(r);
                    v = p.getProperty(key);
                } catch (IOException | IllegalArgumentException ignored) {
                    // defaults
                }
            }
        }
        if (v != null && (v.trim().equalsIgnoreCase("true") || v.trim().equalsIgnoreCase("false"))) {
            return Boolean.parseBoolean(v.trim());
        }
        return def;
    }

    /** An options.txt value as the early part read it (empty default). */
    static String option(String key, String def) {
        return OPTIONS.getOrDefault(key, def);
    }

    /**
     * The game's window is being made from the early one: what that one is, fullscreen or not, when Antimatter or the
     * player made it so. The game's window starts the same way instead of first setting the windowed size (which shrank
     * the window to the launcher size in the middle of the screen until options.txt's fullscreen was applied, seconds
     * later). Null: the game decides as always.
     */
    public static Boolean stateForGame(long window) {
        InstantWindow w = Instant.window;
        return w != null && window != 0 && window == w.windowHandle() ? w.stateForGame() : null;
    }

    /** The player switched on the early window: the game's option has to say the same. */
    public static boolean fullscreenChosen() {
        InstantWindow w = window;
        return w != null && w.touched();
    }

    /** On the game's thread while the game is put together: a picture, the mouse and the keys, when it has been a while. */
    public static void pump() {
        InstantWindow w = window;
        if (w != null) {
            w.pump();
        }
    }

    /** Set by the game side when its window takes over the early one. */
    public static volatile InstantWindow.GameWindow gameWindow;

    /** What the window is by now: for the switch in the early Video Settings, and in options.txt while the game has not read it. */
    static void fullscreenIs(boolean on, boolean write) {
        String v = Boolean.toString(on);
        OPTIONS.put("fullscreen", v);
        Nav n = nav;
        try {
            if (n != null) {
                n.opts.follow("fullscreen", v, write);
            } else if (write) {
                NavOptions.load(FMLPaths.GAMEDIR.get()).follow("fullscreen", v, true);
            }
        } catch (RuntimeException e) {
            log("options.txt: " + e);
        }
    }

    static boolean wantsFullscreen() {
        return "true".equals(OPTIONS.get("fullscreen"));
    }

    static boolean enabled() {
        return enabledSetting;
    }

    private static void readOptions(Path options) {
        try {
            if (!Files.isRegularFile(options)) {
                // A pack's very first launch: the Default Options mod copies its options.txt (GUI scale, resource
                // packs, fullscreen) before the game reads it, so the early screens use that one.
                Path def = options.resolveSibling("config").resolve("defaultoptions").resolve("options.txt");
                if (!Files.isRegularFile(def)) {
                    return;
                }
                options = def;
            }
            for (String line : Files.readAllLines(options, StandardCharsets.UTF_8)) {
                int c = line.indexOf(':');
                if (c > 0) {
                    OPTIONS.put(line.substring(0, c), line.substring(c + 1));
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // no options yet
        }
    }

    /** Options that change how the title screen looks or which screen comes first. */
    private static final String[] VISUAL_OPTIONS = {"version", "guiScale", "lang", "forceUnicodeFont", "japaneseGlyphVariants",
            "resourcePacks", "incompatibleResourcePacks", "hideSplashTexts", "highContrast", "menuBackgroundBlurriness",
            "textBackgroundOpacity", "backgroundForChatOnly", "fullscreen", "onboardAccessibility", "realmsNotifications",
            "narrator", "panoramaScrollSpeed"};

    /** What a recording must match: mods, resource packs, visual options, versions. */
    public static synchronized String fingerprint() {
        if (!fingerprint.isEmpty() || dir == null) {
            return fingerprint;
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            Path game = FMLPaths.GAMEDIR.get();
            add(md, "mc " + ARGS.getOrDefault("fml.mcVersion", "") + " nf " + ARGS.getOrDefault("fml.neoForgeVersion", ""));
            for (String k : VISUAL_OPTIONS) {
                add(md, k + "=" + OPTIONS.getOrDefault(k, ""));
            }
            // Antimatter's own jar is left out: a new build of it does not change the title, and
            // if it ever does, the hand-over proof sees it and records again.
            Path own = NestedModLocator.ownJar();
            listing(md, FMLPaths.MODSDIR.get(), own == null ? null : own.getFileName().toString());
            listing(md, game.resolve("resourcepacks"), null);
            byte[] h = md.digest();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            fingerprint = sb.toString();
        } catch (Exception e) {
            fingerprint = "unknown-" + System.nanoTime();
        }
        return fingerprint;
    }

    private static void add(MessageDigest md, String s) {
        md.update(s.getBytes(StandardCharsets.UTF_8));
        md.update((byte) 0);
    }

    private static void listing(MessageDigest md, Path d, String skip) throws IOException {
        if (!Files.isDirectory(d)) {
            return;
        }
        TreeMap<String, String> files = new TreeMap<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(d)) {
            for (Path p : ds) {
                if (p.getFileName().toString().equals(skip)) {
                    continue;
                }
                try {
                    // Name and size: a launcher that touches or re-copies the same file does not void the recording.
                    files.put(p.getFileName().toString(), Long.toString(Files.size(p)));
                } catch (IOException e) {
                    files.put(p.getFileName().toString(), "?");
                }
            }
        }
        add(md, d.getFileName() + ":" + files);
    }

    /** GL driver identity: renderer and driver version, without the context version (the early window may ask for a newer one). */
    public static String glKey() {
        String v = org.lwjgl.opengl.GL32C.glGetString(org.lwjgl.opengl.GL32C.GL_VERSION);
        v = v == null ? "" : v.replaceFirst("^[0-9.]+\\s*(\\(Core Profile\\))?\\s*", "");
        return org.lwjgl.opengl.GL32C.glGetString(org.lwjgl.opengl.GL32C.GL_RENDERER) + " | " + v;
    }

    /** Null when the pack's "no early window" may be overridden this launch, else why not. */
    static String whyNotOverrideControl(String[] arguments) {
        try {
            // Strikes: a launch that overrode the setting and then never reached the title (crash, kill) leaves
            // override.pending behind. The first strike skips one launch and tries again after; a second strike in
            // a row keeps the pack's setting for good (delete .antimatter/instant/override.off to try again).
            if (Files.exists(dir.resolve("override.off"))) {
                return "the early window failed twice in a row with this pack (delete .antimatter/instant/override.off to try again)";
            }
            if (Files.exists(dir.resolve("override.pending"))) {
                if (Files.exists(dir.resolve("override.failed"))) {
                    Files.move(dir.resolve("override.pending"), dir.resolve("override.off"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    return "the early window failed twice in a row with this pack, so the pack's setting stays from now on";
                }
                Files.move(dir.resolve("override.pending"), dir.resolve("override.failed"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return "an earlier launch with the early window did not reach the title screen (tried again next launch)";
            }
            if (menuMods != null) {
                if (!recordingMatches() && customTitleSource == null) {
                    return "custom menu mod " + menuMods + ": waiting for its screen";
                }
            } else if (!VanillaTitle.findable(ARGS) && !recordingMatches()) {
                return "neither the game's own title assets nor a recording were found";
            }
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("override.pending"), "early window on for a launch that has not reached the title screen yet\n");
            return null;
        } catch (Throwable t) {
            return t.toString();
        }
    }

    private static boolean recordingMatches() {
        try {
            Scene h = Scene.readHeader(dir.resolve("scene.bin"));
            return h != null && h.fingerprint.equals(fingerprint());
        } catch (Throwable t) {
            return false;
        }
    }

    static void clearOverrideMarker() {
        try {
            Files.deleteIfExists(dir.resolve("override.pending"));
            Files.deleteIfExists(dir.resolve("override.failed"));
        } catch (IOException ignored) {
            // retried at the next hand-over
        }
    }

    static void preloadScene() {
        // The loaders decode PNGs through LWJGL (jemalloc). A thread that used jemalloc and then exits runs jemalloc's
        // thread cleanup, which crashed the JVM once on the pack (SIGSEGV in libjemalloc.so right at the loader's exit,
        // 1.8 s into the launch). So the loader threads never exit: each runs its task, then parks for good (daemon,
        // so the JVM still exits normally).
        java.util.concurrent.Executor daemon = r -> {
            Thread t = new Thread(() -> {
                r.run();
                while (true) {
                    java.util.concurrent.locks.LockSupport.park();
                }
            }, "antimatter-instant-load");
            t.setDaemon(true);
            t.start();
        };
        vanillaFuture = CompletableFuture.supplyAsync(() -> {
            long t0 = System.nanoTime();
            VanillaTitle v = VanillaTitle.load(ARGS, OPTIONS);
            if (v != null) {
                log(String.format(Locale.ROOT, "game's own title assets read in %.0f ms", (System.nanoTime() - t0) / 1e6));
                try {
                    EarlyClick.start(v, OPTIONS); // its own thread: resolve, decode, open audio
                } catch (Throwable t) {
                    log("early click sound not started: " + t);
                }
                if (fancySetting && menuMods != null && menuMods.contains("FancyMenu")) {
                    long t1 = System.nanoTime();
                    fancy = FancyTitle.load(ARGS, OPTIONS, v);
                    if (fancy != null) {
                        log(String.format(Locale.ROOT, "FancyMenu layouts and images read in %.0f ms", (System.nanoTime() - t1) / 1e6));
                    }
                }
            }
            return v;
        }, daemon);
        preload = CompletableFuture.supplyAsync(Instant::loadScene, daemon);
        extrasFuture = CompletableFuture.supplyAsync(Instant::loadExtras, daemon);
    }

    /**
     * The early window is not ours this launch (the pack's custom menu is not proven yet, or the pack turned FML's
     * window off): the game's title assets and the FancyMenu layouts still load in the background, so the real title
     * can be compared with the early render once it is up ({@link #fancyCheck}) and the next launch can show it.
     */
    static void preloadForCheck() {
        if (vanillaFuture != null || menuMods == null || !menuMods.contains("FancyMenu") || !fancySetting) {
            return;
        }
        java.util.concurrent.Executor daemon = r -> {
            Thread t = new Thread(() -> {
                r.run();
                while (true) {
                    java.util.concurrent.locks.LockSupport.park();
                }
            }, "antimatter-instant-load");
            t.setDaemon(true);
            t.start();
        };
        vanillaFuture = CompletableFuture.supplyAsync(() -> {
            VanillaTitle v = VanillaTitle.load(ARGS, OPTIONS);
            if (v != null) {
                fancy = FancyTitle.load(ARGS, OPTIONS, v);
            }
            return v;
        }, daemon);
    }

    /**
     * The real title is up and the check is done or not needed: the layouts, images and animation frames (115 MB on
     * Infinity) are let go for the rest of the session.
     */
    public static void dropFancy() {
        if (fancy != null) {
            fancy = null;
            log("FancyMenu early screens released");
        }
    }

    /** True while this launch still has to compare the real FancyMenu title with the early render. */
    public static boolean fancyCheckWanted() {
        return !fancyCheckDone && menuMods != null && fancySetting && !fancyFingerprint.isEmpty() && vanillaFuture != null
                && vanillaFuture.isDone() && fancy != null && (!fancyVerdictKnown || fancyShown);
    }

    private static long fancyTooltipSince;
    private static Scene checkScene;

    /**
     * The faithfulness check, on the game's render thread right after the real title screen drew a frame (settled:
     * open for a few seconds): the early FancyMenu render for this window, with the same hovered button and panorama
     * angle, is drawn offscreen and compared with the real frame. The verdict decides whether later launches show the
     * early render. Returns null while it waits (the mouse is on a button with a tooltip the render does not draw).
     */
    public static String fancyCheck(int gameFramebuffer, int fbW, int fbH, int winW, int winH, double mouseX, double mouseY,
                                    float yaw, long millis) {
        FancyTitle f = fancy;
        if (f == null || fancyCheckDone) {
            return null;
        }
        Scene s = checkScene;
        if (s == null || s.fbW != fbW || s.fbH != fbH) {
            s = checkScene = f.build(fbW, fbH, winW, winH, OPTIONS, true); // once, not every frame while it waits
        }
        if (s == null) {
            fancyCheckDone = true;
            CustomMenus.write(dir, new CustomMenus.Verdict(fancyFingerprint, false, "the layout could not be drawn"));
            return "the layout could not be drawn: fail";
        }
        int hovered = -1;
        for (int i = 0; i < s.widgets.size() && hovered < 0; i++) {
            Scene.Widget w = s.widgets.get(i);
            if (mouseX >= w.x && mouseY >= w.y && mouseX < w.x + w.w && mouseY < w.y + w.h) {
                hovered = i;
            }
        }
        List<int[]> masks = new ArrayList<>();
        if (hovered >= 0 && s.widgets.get(hovered).tooltip) {
            long now = System.nanoTime();
            if (fancyTooltipSince == 0) {
                fancyTooltipSince = now;
            }
            if (now - fancyTooltipSince < 20_000_000_000L) {
                return null;
            }
            // The mouse stayed on it (the game puts the cursor in the middle of the window, often on a button): the
            // tooltip's area around the cursor is left out.
            masks.add(new int[]{(int) ((mouseX - 160) * s.guiScale), (int) ((mouseY - 30) * s.guiScale),
                    (int) ((mouseX + 160) * s.guiScale), (int) ((mouseY + 30) * s.guiScale)});
        }
        fancyCheckDone = true;
        checkScene = null;
        Replayer.Saved saved = new Replayer.Saved(16);
        Replayer r = new Replayer(s);
        try {
            ByteBuffer game = Replayer.readPixels(gameFramebuffer, fbW, fbH);
            r.init();
            Replayer.Params p = new Replayer.Params();
            p.frame = hovered >= 0 ? 1 + hovered : 0;
            p.yaw = yaw;
            p.millis = millis;
            p.mouseX = (float) mouseX; // a player model follows the game's own cursor
            p.mouseY = (float) mouseY;
            p.splash = splashChoice >= 0 && splashChoice < s.splashes.size() ? splashChoice : s.splashes.isEmpty() ? -1 : 0;
            r.render(p);
            ByteBuffer ours = Replayer.readPixels(r.framebuffer0(), fbW, fbH);
            for (int[] a : s.animated) {
                masks.add(new int[]{(int) Math.floor(a[0] * s.guiScale) - 1, (int) Math.floor(a[1] * s.guiScale) - 1,
                        (int) Math.ceil(a[2] * s.guiScale) + 1, (int) Math.ceil(a[3] * s.guiScale) + 1});
            }
            CustomMenus.Check c = CustomMenus.compare(game, ours, fbW, fbH, Math.max(2, (int) Math.ceil(s.guiScale)), masks);
            if (!c.pass()) {
                writeCheckImages(game, ours, fbW, fbH, "");
            }
            String summary = c.summary() + (hovered >= 0 ? ", " + s.widgets.get(hovered).label + " hovered" : "") + ", "
                    + fbW + "x" + fbH;
            CustomMenus.write(dir, new CustomMenus.Verdict(fancyFingerprint, c.pass(), summary));
            return (c.pass() ? "pass" : "fail") + ": " + summary + (c.pass() ? "" : " (images in .antimatter/instant/fancy-*.png)");
        } catch (Throwable t) {
            return "check failed to run: " + t;
        } finally {
            r.delete();
            saved.restore();
        }
    }

    private static void writeCheckImages(ByteBuffer real, ByteBuffer ours, int w, int h, String what) {
        String pre = what.isEmpty() ? "fancy-" : "fancy-" + what + "-";
        try {
            Files.createDirectories(dir);
            ByteBuffer diff = org.lwjgl.system.MemoryUtil.memAlloc(w * h * 4);
            try {
                for (int i = 0; i < w * h; i++) {
                    int o = i * 4, d = 0;
                    for (int c = 0; c < 3; c++) {
                        d = Math.max(d, Math.abs((real.get(o + c) & 0xFF) - (ours.get(o + c) & 0xFF)));
                    }
                    int g = (real.get(o) & 0xFF) / 3;
                    boolean bad = d > CustomMenus.TOLERANCE;
                    diff.put(o, (byte) (bad ? 255 : g)).put(o + 1, (byte) (bad ? 0 : g)).put(o + 2, (byte) (bad ? 0 : g)).put(o + 3, (byte) 255);
                }
                org.lwjgl.stb.STBImageWrite.stbi_flip_vertically_on_write(true);
                org.lwjgl.stb.STBImageWrite.stbi_write_png(dir.resolve(pre + "real.png").toString(), w, h, 4, real, w * 4);
                org.lwjgl.stb.STBImageWrite.stbi_write_png(dir.resolve(pre + "early.png").toString(), w, h, 4, ours, w * 4);
                org.lwjgl.stb.STBImageWrite.stbi_write_png(dir.resolve(pre + "diff.png").toString(), w, h, 4, diff, w * 4);
                org.lwjgl.stb.STBImageWrite.stbi_flip_vertically_on_write(false);
            } finally {
                org.lwjgl.system.MemoryUtil.memFree(diff);
            }
        } catch (Throwable t) {
            log("could not write the FancyMenu check images: " + t);
        }
    }

    private static CompletableFuture<VanillaTitle> vanillaFuture;

    static CompletableFuture<VanillaTitle> vanillaFuture() {
        return vanillaFuture;
    }

    /**
     * The vanilla-style title laid out for this window (first launch, any size, fullscreen, after a resize), or null
     * when the game's own assets were not found.
     */
    static Scene synthetic(int fbW, int fbH, int winW, int winH) {
        if (menuMods != null) {
            if (extrasLogged == null) {
                extrasLogged = "menu";
                log("title extras: not used, the pack has a menu mod (" + menuMods + "): its own title or nothing");
            }
            Scene custom = customTitle(fbW, fbH, winW, winH);
            if (custom != null) {
                return custom;
            }
            return null; // never the vanilla-style title in a pack that changes its title or loading screen
        }
        VanillaTitle v = vanillaFuture == null ? null : vanillaFuture.getNow(null);
        if (v == null) {
            return null;
        }
        // The same line across relayouts (a resize, the mod count arriving), by its text.
        String keep = splashChoice >= 0 && splashScene != null && splashScene.synthetic && splashChoice < splashScene.splashes.size()
                ? splashScene.splashes.get(splashChoice).text : null;
        v.keepSplash(keep);
        Scene s = v.build(fbW, fbH, winW, winH, OPTIONS);
        List<Scene.Splash> own = new ArrayList<>(s.splashes);
        Scene ex = extras;
        if (ex != null) {
            String why = extrasMisfit(ex, s);
            String placed = why == null ? Scene.addExtras(s, ex) : null;
            String line = why != null ? "title extras: not shown, " + why
                    : "title extras: " + placed + (ex.frames.get(0).stream().anyMatch(o -> o.tag == Scene.TAG_BLINK) ? ", NeoForge's update mark" : "")
                    + (ex.frames.get(0).stream().anyMatch(o -> o.tag == Scene.TAG_LOGO) ? ", the game's logo" : "")
                    + (ex.splashes.isEmpty() ? "" : ", " + ex.splashes.size() + " splash lines") + " (" + s.guiW + "x" + s.guiH + " GUI)";
            if (!line.equals(extrasLogged)) {
                extrasLogged = line;
                log(line);
            }
        } else if (extrasLogged == null) {
            extrasLogged = "none";
            log("title extras: none this launch, " + extrasWhy);
        }
        int same = -1;
        for (int i = 0; keep != null && i < s.splashes.size() && same < 0; i++) {
            if (s.splashes.get(i).text.equals(keep)) {
                same = i;
            }
        }
        for (int i = 0; keep != null && i < own.size() && same < 0; i++) { // the recorded lines came in only now
            if (own.get(i).text.equals(keep)) {
                same = s.splashes.size();
                s.splashes.add(own.get(i));
            }
        }
        splashChoice = same >= 0 ? same : chooseSplash(s);
        splashScene = s;
        return s;
    }

    private static Scene splashScene;

    /** The mods folder alone (not the options): what the branding line's mod count depends on. */
    private static String modsKey() {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            add(md, "mods nf " + ARGS.getOrDefault("fml.neoForgeVersion", ""));
            Path own = NestedModLocator.ownJar();
            listing(md, FMLPaths.MODSDIR.get(), own == null ? null : own.getFileName().toString());
            byte[] h = md.digest();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "unknown";
        }
    }

    /** The mod count the real title's branding line showed at the last launch with these mods, or -1. */
    static int lastModCount() {
        try {
            List<String> l = Files.readAllLines(dir.resolve("modcount.txt"));
            return l.size() >= 2 && l.get(0).equals(modsKey()) ? Integer.parseInt(l.get(1).trim()) : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    /** Notes the real title's mod count, so the next vanilla-style title shows it from its first frame. */
    public static void noteModCount(int n) {
        try {
            if (dir != null && lastModCount() != n) {
                Files.createDirectories(dir);
                Files.writeString(dir.resolve("modcount.txt"), modsKey() + "\n" + n + "\n");
            }
        } catch (Exception ignored) {
            // next launch counts the jars
        }
    }

    // ---------------------------------------------------------------- title extras (what mods add to the title)

    private static CompletableFuture<Scene> extrasFuture;
    /** The title extras recorded at an earlier launch, valid for this one (every mod they came from is installed), or null. */
    private static volatile Scene extras;
    private static String extrasLogged;

    static CompletableFuture<Scene> extrasFuture() {
        return extrasFuture;
    }

    /**
     * What the extras must match besides their mods: versions, the options that change how the title looks, and the
     * resource packs. Unlike {@link #fingerprint()} it leaves the mods folder out: each extra names its own mod.
     */
    public static synchronized String extrasKey() {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            add(md, "extras mc " + ARGS.getOrDefault("fml.mcVersion", "") + " nf " + ARGS.getOrDefault("fml.neoForgeVersion", ""));
            for (String k : VISUAL_OPTIONS) {
                if (!k.equals("guiScale") && !k.equals("fullscreen")) { // the extras are placed for any window and GUI scale
                    add(md, k + "=" + OPTIONS.getOrDefault(k, ""));
                }
            }
            listing(md, FMLPaths.GAMEDIR.get().resolve("resourcepacks"), null);
            byte[] h = md.digest();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static Scene loadExtras() {
        try {
            Path f = dir.resolve("extras.bin");
            if (!Files.isRegularFile(f)) {
                return null;
            }
            Scene s = Scene.read(f);
            if (s == null) {
                extrasWhy = "the recorded file is from another version (recorded again at this launch's title)";
                return null;
            }
            if (!s.fingerprint.equals(extrasKey())) {
                extrasWhy = "options, resource packs or versions changed since they were recorded (recorded again at this launch's title)";
                return null;
            }
            for (Scene.Widget w : s.widgets) {
                // A mod updated since (another jar name, same name before its version) still counts as there.
                w.gone = w.owner.startsWith("fingerprint:") ? !w.owner.equals("fingerprint:" + fingerprint()) : !w.owner.isEmpty() && !modPresent(w.owner);
            }
            s.inflateTextures();
            extras = s;
            return s;
        } catch (Throwable t) {
            log("title extras unreadable: " + t);
            return null;
        }
    }

    /** Why there are no title extras this launch (for the log), when there are none. */
    private static volatile String extrasWhy = "none recorded yet (they are recorded on a title open for a second after loading)";

    /**
     * True when this mod jar is in mods/, or a jar with the same name up to its version (an update of the same mod:
     * "create-1.21.1-6.0.10.jar" and "create-1.21.1-6.0.11.jar" both start "create-" before a digit).
     */
    static boolean modPresent(String jar) {
        Path mods = FMLPaths.MODSDIR.get();
        if (Files.isRegularFile(mods.resolve(jar))) {
            return true;
        }
        String stem = modStem(jar);
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(mods, "*.jar")) {
            for (Path p : ds) {
                if (modStem(p.getFileName().toString()).equals(stem)) {
                    return true;
                }
            }
        } catch (IOException ignored) {
            // not there
        }
        return false;
    }

    /** A mod jar's name up to its version ("create-1.21.1-6.0.10.jar": "create"), the whole name when it has none. */
    public static String modStem(String jar) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+?)[-_+]v?\\d").matcher(jar);
        return m.find() ? m.group(1) : jar.endsWith(".jar") ? jar.substring(0, jar.length() - 4) : jar;
    }

    /** Null when the extras fit this vanilla-style layout (same framebuffer, GUI size and scale, GL driver), else why not. */
    private static String extrasMisfit(Scene ex, Scene s) {
        // Any window and GUI scale: the extras are placed for this layout (Scene.addExtras).
        if (!ex.glRenderer.equals(glKey())) {
            return "recorded with another GL driver";
        }
        return null;
    }

    /**
     * True when the early vanilla-style title already had exactly these extras for this window (so nothing needs
     * recording): same mod buttons in the same places, and NeoForge's update mark shown or not alike.
     */
    public static boolean extrasShow(int guiW, int guiH, List<Scene.Widget> widgets, boolean mark) {
        Scene ex = extras;
        if (ex == null || !ex.glRenderer.equals(glKey()) || ex.widgets.size() != widgets.size()
                || mark != ex.frames.get(0).stream().anyMatch(o -> o.tag == Scene.TAG_BLINK)
                || ex.frames.get(0).stream().noneMatch(o -> o.tag == Scene.TAG_LOGO)
                || ex.frames.get(0).stream().anyMatch(o -> o.tag == Scene.TAG_NONE && o.type == Scene.OP_DRAW)) {
            return false;
        }
        boolean sameGui = ex.guiW == guiW && ex.guiH == guiH;
        for (int i = 0; i < widgets.size(); i++) {
            Scene.Widget a = ex.widgets.get(i), b = widgets.get(i);
            // Where the recorded widget would go on this screen (its anchor), against where the real one is.
            int x = a.ax >= 0 ? Scene.quarter(guiW, a.ax) + a.bx : sameGui ? a.x : Integer.MIN_VALUE;
            int y = a.ay >= 0 ? Scene.quarter(guiH, a.ay) + a.by : sameGui ? a.y : Integer.MIN_VALUE;
            if (x != b.x || y != b.y || a.w != b.w || a.h != b.h || !a.label.equals(b.label) || !a.owner.equals(b.owner)
                    || !java.util.Objects.equals(a.action, b.action)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Writes the title extras next to the recording after a self-test: read back, replayed alone (without the update
     * mark) in this GL context and compared with the pixels the game drew for them. Null when saved, else why not.
     */
    public static String saveExtras(Scene s, ByteBuffer plainPixels, Path file) {
        Path pending = file.resolveSibling("extras.pending");
        try {
            s.write(pending);
            Scene back = Scene.read(pending);
            if (back == null) {
                return "written extras did not read back";
            }
            back.inflateTextures();
            int cut = Scene.cropTextures(back);
            String fail = selfTest(withoutMarks(back), new Replayer.Params(), plainPixels, true);
            if (fail != null && cut > 0) {
                back = Scene.read(pending);
                back.inflateTextures();
                cut = 0;
                fail = selfTest(withoutMarks(back), new Replayer.Params(), plainPixels, true);
            }
            if (fail != null) {
                return fail + " in the extras self-test";
            }
            if (cut > 0) {
                back.write(pending);
            }
            Files.move(pending, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            return null;
        } catch (Throwable t) {
            return "save failed: " + t;
        } finally {
            try {
                Files.deleteIfExists(pending);
            } catch (IOException ignored) {
                // left for the next save
            }
        }
    }

    /** The extras' plain frame without NeoForge's update mark (the self-test's reference has the widgets alone). */
    private static Scene withoutMarks(Scene s) {
        Scene t = new Scene();
        t.fbW = s.fbW;
        t.fbH = s.fbH;
        t.guiW = s.guiW;
        t.guiH = s.guiH;
        t.guiScale = s.guiScale;
        t.mainColorTex = s.mainColorTex;
        t.mainDepthTex = s.mainDepthTex;
        t.programs.addAll(s.programs);
        t.textures.addAll(s.textures);
        t.fbos.addAll(s.fbos);
        List<Scene.Op> f = new ArrayList<>();
        for (Scene.Op o : s.frames.get(0)) {
            if (o.tag != Scene.TAG_BLINK) {
                f.add(o);
            }
        }
        t.frames.add(f);
        return t;
    }

    static boolean modsChanged(Scene s) {
        VanillaTitle v = vanillaFuture == null ? null : vanillaFuture.getNow(null);
        return v != null && v.modsChanged(s);
    }

    static void useRecordingSplash(Scene s) {
        splashScene = s;
        splashChoice = chooseSplash(s);
    }

    /** Swaps the shown scene (a resize: the vanilla-style title laid out again). */
    static void replaced(Replayer r) {
        replayer = r;
    }

    static CompletableFuture<Scene> sceneFuture() {
        return preload;
    }

    private static Scene loadScene() {
        try {
            long t0 = System.nanoTime();
            if ("true".equals(OPTIONS.get("onboardAccessibility"))) {
                state = "first launch shows the accessibility screen";
                return null;
            }
            Path f = dir.resolve("scene.bin");
            if (!Files.isRegularFile(f)) {
                state = "no recording yet (this launch records one)";
                return null;
            }
            Scene s = Scene.read(f);
            if (s == null) {
                state = "recording unreadable (this launch records a new one)";
                return null;
            }
            if (!s.fingerprint.equals(fingerprint())) {
                state = "mods, packs or options changed since the recording (this launch records a new one)";
                return null;
            }
            if (s.endsOffscreen()) {
                state = "recording ends in another framebuffer (made by an older version; not used)";
                return null;
            }
            s.inflateTextures();
            log(String.format(Locale.ROOT, "recording loaded in %.0f ms: %d ops, %d programs, %d textures (%.1f MB), %d buttons",
                    (System.nanoTime() - t0) / 1e6, s.opCount(), s.programs.size(), s.textures.size(), s.textureBytes() / 1e6, s.widgets.size()));
            state = "recording ready";
            return s;
        } catch (Throwable t) {
            state = "recording failed to load: " + t;
            log(state);
            return null;
        }
    }

    /** Same splash rules as the game: dates first, otherwise a random line (each launch another one). */
    private static int chooseSplash(Scene s) {
        if (s.splashes.isEmpty()) {
            return -1;
        }
        LocalDate d = LocalDate.now();
        int want = d.getMonthValue() == 12 && d.getDayOfMonth() == 24 ? Scene.SPLASH_CHRISTMAS
                : d.getMonthValue() == 1 && d.getDayOfMonth() == 1 ? Scene.SPLASH_NEW_YEAR
                : d.getMonthValue() == 10 && d.getDayOfMonth() == 31 ? Scene.SPLASH_HALLOWEEN : Scene.SPLASH_NORMAL;
        List<Integer> pick = new ArrayList<>();
        for (int i = 0; i < s.splashes.size(); i++) {
            int k = s.splashes.get(i).kind;
            if (k == want || (want == Scene.SPLASH_NORMAL && k == Scene.SPLASH_CURRENT)) {
                pick.add(i);
            }
        }
        if (pick.isEmpty()) {
            return -1;
        }
        return pick.get(ThreadLocalRandom.current().nextInt(pick.size()));
    }

    // ---------------------------------------------------------------- time, marks, bar

    private static long jvmStart() {
        try {
            // A launch that relaunched itself with JVM flags (JvmBoost) counts from the first process's start.
            String t0 = System.getProperty("antimatter.jvm.t0");
            if (t0 != null) {
                return Long.parseLong(t0);
            }
            return ManagementFactory.getRuntimeMXBean().getStartTime();
        } catch (Throwable t) {
            return System.currentTimeMillis();
        }
    }

    /** Seconds since JVM start (the boot probe's clock). */
    public static double now() {
        return (MS0 - JVM_START_MS) / 1000.0 + (System.nanoTime() - NANO0) / 1e9;
    }

    public static void mark(String name) {
        Timeline.mark(name, now());
    }

    public static void mark(String name, double t) {
        Timeline.mark(name, t);
    }

    /** The bar's value now: weighted by last launch's phase times, eased, never going back. -1 when unknown. */
    public static synchronized float bar() {
        float f = Timeline.fraction(now());
        if (f < 0) {
            return -1;
        }
        barShown = Math.max(barShown, barShown + (f - barShown) * 0.25f);
        return Math.min(1f, barShown);
    }

    public static boolean loadingDone() {
        return Timeline.done();
    }

    // ---------------------------------------------------------------- showing

    static void startShowing(Replayer r, long win) {
        replayer = r;
        showNanos = System.nanoTime();
        state = "showing";
        if (navSetting && onboardingDue()) {
            Nav n = navFor();
            if (n != null) {
                n.pushOnboarding();
                log("early screen: the accessibility onboarding screen first (first launch)");
            }
        }
    }

    static void firstFrame() {
        mark("instant.home");
        log(String.format(Locale.ROOT, "home screen shown at %.2f s (window at %.2f s)", Timeline.get("instant.home"), Timeline.get("early.window")));
    }

    /** Render thread, once: the loading screen that stood in the window before the game, so that the game's goes on where it is. Null: there was none. */
    public static GlowLoading loading() {
        InstantWindow w = window;
        return w == null ? null : w.takeLoading();
    }

    static void refused(String why) {
        state = "not shown: " + why;
        log("instant home not shown: " + why);
    }

    static void abandoned(String why) {
        state = "stopped: " + why;
        replayer = null;
        log("instant home stopped, FML's window takes over: " + why);
    }

    /** Spin in degrees, at the game's rate (0.1 degree per tick at panorama speed 1). */
    public static float spin() {
        if (panoramaPaused) {
            return pausedSpin;
        }
        Scene s = replayer != null ? replayer.scene() : null;
        float speed = s != null ? s.panoramaSpeed : 1f;
        double t = (System.nanoTime() - showNanos) / 1e9;
        return (float) ((t * 20.0 * 0.1 * speed + spinOffset) % 360.0);
    }

    private static volatile boolean panoramaPaused;
    private static volatile float pausedSpin;

    /**
     * The accessibility onboarding screen draws the panorama with no time passing: the spin stands while it is on top
     * and goes on from there when another screen is (the game's spin does the same).
     */
    static synchronized void pausePanorama(boolean pause) {
        if (pause == panoramaPaused) {
            return;
        }
        if (pause) {
            pausedSpin = spin();
            panoramaPaused = true;
        } else {
            spinOffset = pausedSpin;
            showNanos = System.nanoTime();
            panoramaPaused = false;
        }
    }

    // ---------------------------------------------------------------- accessibility onboarding (first launch)

    /**
     * The game shows its accessibility onboarding screen before the title when options.txt does not say it is done
     * (no options.txt, or onboardAccessibility not false). Not when a FancyMenu layout changes that screen (only the
     * pack's own look would do).
     */
    static boolean onboardingDue() {
        if ("false".equals(OPTIONS.get("onboardAccessibility"))) {
            return false;
        }
        String mm = menuMods;
        if (mm != null && mm.contains("FancyMenu")) {
            Path cust = FMLPaths.GAMEDIR.get().resolve("config").resolve("fancymenu").resolve("customization");
            try (java.util.stream.Stream<Path> files = Files.list(cust)) {
                if (files.anyMatch(f -> {
                    try {
                        return Files.readString(f).toLowerCase(Locale.ROOT).contains("onboarding");
                    } catch (IOException e) {
                        return false;
                    }
                })) {
                    log("early accessibility onboarding not drawn: a FancyMenu layout changes that screen");
                    return false;
                }
            } catch (IOException ignored) {
                // no layouts
            }
        }
        return true;
    }

    /** True when the player finished the onboarding on the early screen (the game must not show it again). */
    public static boolean onboardingFinishedEarly() {
        Nav n = nav != null ? nav : lostNav;
        return n != null && n.onboardingFinished || onboardingDoneEarly;
    }

    private static volatile boolean onboardingDoneEarly;

    static Replayer.Params params() {
        Replayer.Params p = new Replayer.Params();
        int h = hover, q = queued;
        p.frame = h >= 0 ? 1 + h : q >= 0 ? 1 + q : 0;
        p.yaw = -spin();
        p.millis = System.nanoTime() / 1_000_000L;
        p.splash = splashChoice;
        p.bar = bar();
        p.queued = q;
        p.mouseX = mouseGuiX;
        p.mouseY = mouseGuiY;
        return p;
    }

    /** The cursor in the early screen's GUI pixels, as the game computes it (window position times GUI size over window size). */
    private static volatile float mouseGuiX = Float.NaN, mouseGuiY = Float.NaN;

    /** Hover follows the cursor (read live from the window system each frame). */
    static void input(long win) {
        Replayer r = replayer;
        if (r == null || navActive()) {
            return;
        }
        hover = widgetAt(win, r.scene());
    }

    private static int widgetAt(long win, Scene s) {
        double[] cx = new double[1], cy = new double[1];
        GLFW.glfwGetCursorPos(win, cx, cy);
        int[] ww = new int[1], wh = new int[1];
        GLFW.glfwGetWindowSize(win, ww, wh);
        if (ww[0] <= 0 || wh[0] <= 0) {
            return -1;
        }
        int gx = (int) (cx[0] * s.guiW / ww[0]);
        int gy = (int) (cy[0] * s.guiH / wh[0]);
        mouseGuiX = (float) (cx[0] * s.guiW / ww[0]);
        mouseGuiY = (float) (cy[0] * s.guiH / wh[0]);
        for (int i = 0; i < s.widgets.size(); i++) {
            Scene.Widget w = s.widgets.get(i);
            if (gx >= w.x && gy >= w.y && gx < w.x + w.w && gy < w.y + w.h) {
                return i;
            }
        }
        return -1;
    }

    /**
     * A mouse button event while the home screen is up (from our window callback before the hand-over, from the
     * game's mouse handler after it). Returns true when it was ours, so the game does not also act on it (it would
     * grab the mouse with no screen open).
     */
    public static boolean onButton(long win, int button, int action) {
        Replayer r = replayer;
        InstantWindow w = window;
        if (r == null || w == null || !(w.showing() || covering)) {
            return false;
        }
        Nav n = nav;
        if (n != null && n.active()) {
            try {
                navCursor(n, win);
                n.button(button, action == GLFW.GLFW_PRESS);
            } catch (Throwable t) {
                navFailed(t);
            }
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && action == GLFW.GLFW_PRESS) {
            Scene s = r.scene();
            int over = widgetAt(win, s);
            if (over >= 0) {
                click(); // the game's button click, at once
            }
            Nav nv = navFor();
            if (over >= 0 && nv != null && queued < 0) {
                String act = Nav.action(s.widgets.get(over), vanillaFuture.getNow(null));
                if (act != null && !act.equals("quit")) {
                    try {
                        if (nv.openFromTitle(act)) {
                            hover = -1;
                            return true;
                        }
                    } catch (Throwable t) {
                        navFailed(t);
                    }
                }
            }
            if (over >= 0) {
                if (s.widgets.get(over).quit) {
                    quit = true;
                } else {
                    queued = over;
                    log("click queued: " + s.widgets.get(over).label + " (runs when the game is ready)");
                }
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- click sound

    /**
     * The game side sets this once its sound engine is up: from then on the game plays the clicks (early screens that
     * are still up included), so a click is never played twice.
     */
    public static volatile Runnable gameClick;

    /** A button press on an early screen: the click sound the game would play, right away. */
    static void click() {
        Runnable g = gameClick;
        if (g != null) {
            try {
                g.run();
            } catch (Throwable ignored) {
                // no sound rather than no click
            }
            return;
        }
        EarlyClick.play();
    }

    /** The game is starting its sound engine: the early click's audio closes first. */
    public static void realSoundStarting() {
        try {
            EarlyClick.stop();
        } catch (Throwable ignored) {
            // its own device and context; the game's do not depend on it
        }
    }

    // ---------------------------------------------------------------- early menus

    /** The early menus, made on first use (the game's own title files must be loaded); null when off or failed. */
    private static synchronized Nav navFor() {
        if (nav != null || !navSetting) {
            return nav;
        }
        VanillaTitle v = vanillaFuture == null ? null : vanillaFuture.getNow(null);
        if (v == null) {
            return null;
        }
        try {
            nav = new Nav(v, FMLPaths.GAMEDIR.get());
        } catch (Throwable t) {
            navFailed(t);
        }
        return nav;
    }

    /** Anything wrong in the early menus: they close for this launch, the picture with queued clicks remains. */
    static void navFailed(Throwable t) {
        log("early menus off for this launch: " + t);
        navSetting = false;
        Nav n = nav;
        nav = null;
        lostNav = n;
    }

    private static volatile Nav lostNav;

    private static volatile boolean shownRecording, shownCustom;
    private static volatile String navLog = "not used";

    public static boolean wasShownRecording() {
        return shownRecording;
    }

    public static boolean wasShownCustom() {
        return shownCustom;
    }

    /** What the player did in the early menus this launch, for /antimatter boot. */
    public static String navSummary() {
        return navLog;
    }

    static void navNote(String s) {
        navLog = s;
    }

    static void noteShown(boolean recording, boolean custom) {
        shownRecording = recording;
        shownCustom = custom;
    }

    /** An option changed in the early menus: the early title is laid out again with it (GUI scale, language...). */
    static void optionChanged(String key, String value) {
        OPTIONS.put(key, value);
        if (key.equals("soundCategory_master")) {
            EarlyClick.master(value);
        }
        InstantWindow w = window;
        if (key.equals("fullscreen") && w != null) {
            w.askFull(value.equals("true"));
        }
        VanillaTitle v = vanillaFuture == null ? null : vanillaFuture.getNow(null);
        if (v != null && (key.equals("guiScale") || key.equals("forceUnicodeFont") || key.equals("lang") || key.equals("panoramaScrollSpeed"))) {
            v.relayout();
        }
    }

    /** True while an early menu screen (not the title) is open. */
    public static boolean navActive() {
        Nav n = nav;
        return n != null && n.active();
    }

    /** The game's early window can close before the menu on top of the real title hands over. */
    public static boolean acceptsMenuInput() {
        return (showing() || covering && replayer != null) && navActive();
    }

    /** Draws the open early menu into the replay's framebuffer; false when the title (the replay) should draw. */
    static boolean navRender(Replayer r, long win) {
        Nav n = nav;
        if (n == null || !n.active()) {
            return false;
        }
        try {
            InstantWindow w = window;
            if (w != null && w.settled()) {
                n.opts.follow("fullscreen", Boolean.toString(w.isFull()), false);
            }
            double[] cx = new double[1], cy = new double[1];
            GLFW.glfwGetCursorPos(win, cx, cy);
            int[] ww = new int[1], wh = new int[1];
            GLFW.glfwGetWindowSize(win, ww, wh);
            Scene s = r.scene();
            n.render(r.framebuffer0(), s.fbW, s.fbH, ww[0], wh[0], cx[0], cy[0], -spin(), bar());
            return true;
        } catch (Throwable t) {
            navFailed(t);
            return false;
        }
    }

    private static void navCursor(Nav n, long win) {
        double[] cx = new double[1], cy = new double[1];
        GLFW.glfwGetCursorPos(win, cx, cy);
        int[] ww = new int[1], wh = new int[1];
        GLFW.glfwGetWindowSize(win, ww, wh);
        n.cursor(cx[0], cy[0], ww[0], wh[0]);
    }

    public static void navScroll(double dy) {
        Nav n = nav;
        if (n != null && n.active()) {
            try {
                long win = windowHandle();
                if (win != 0) {
                    navCursor(n, win);
                }
                n.scroll(dy);
            } catch (Throwable t) {
                navFailed(t);
            }
        }
    }

    public static void navKey(int key, int action, int mods) {
        Nav n = nav;
        if (n != null && n.active() && action != GLFW.GLFW_RELEASE) {
            try {
                n.key(key, mods);
            } catch (Throwable t) {
                navFailed(t);
            }
        }
    }

    public static void navChar(int cp) {
        Nav n = nav;
        if (n != null && n.active()) {
            try {
                n.chr(cp);
            } catch (Throwable t) {
                navFailed(t);
            }
        }
    }

    /** What the hand-over needs from the early menus (null when there is nothing to do). */
    public record NavHandOver(String path, Map<String, String> options, String select, String action, String arg, String click,
                              VideoTabs.View video, Map<String, String> videoEdits) {
    }

    public static NavHandOver navHandOver() {
        Nav n = nav;
        if (n == null) {
            return null;
        }
        synchronized (n) {
            Map<String, String> opts = n.changedOptions();
            String path = n.queuedAction != null ? n.queuedPath : n.path();
            if (path.isEmpty() && opts.isEmpty() && n.videoEdits.isEmpty() && n.queuedAction == null) {
                return null;
            }
            String sel = n.queuedAction != null ? n.queuedSelect : n.currentSelection();
            return new NavHandOver(path, opts, sel, n.queuedAction, n.queuedArg, n.queuedClick, n.videoView(), Map.copyOf(n.videoEdits));
        }
    }

    // ---------------------------------------------------------------- game side API

    /** True while the recorded home screen is what the player sees. */
    public static boolean showing() {
        InstantWindow w = window;
        return w != null && w.showing() && replayer != null;
    }

    /** Draws the home screen into the game's frame (over its loading screen), {@code drawFramebuffer} being its target. */
    public static boolean renderInGame(int drawFramebuffer) {
        InstantWindow w = window;
        Replayer r = replayer;
        if (w == null || r == null) {
            return false;
        }
        w.hear();
        w.switchWithFrame();
        Replayer.Saved saved = new Replayer.Saved(16);
        try {
            r = w.fitToWindow();
        } catch (Throwable t) {
            saved.restore();
            abandoned("relayout failed: " + t);
            return false;
        }
        if (r == null) {
            saved.restore();
            abandoned("the window was resized and no vanilla-style title is available");
            return false;
        }
        try {
            input(w.windowHandle());
            if (!navRender(r, w.windowHandle())) {
                r.render(params());
            }
            w.blit(r, drawFramebuffer);
        } finally {
            saved.restore();
        }
        return true;
    }

    public static long windowHandle() {
        InstantWindow w = window;
        return w == null ? 0 : w.windowHandle();
    }

    public static void setCovering(boolean on) {
        covering = on;
    }

    public static boolean quitRequested() {
        return quit;
    }

    /** The button the player clicked before the game was ready, or -1. Clears it. */
    /** A click is waiting for the real screen. */
    public static boolean clickWaiting() {
        return queued >= 0;
    }

    public static int takeQueued() {
        int q = queued;
        queued = -1;
        return q;
    }

    public static Scene scene() {
        Replayer r = replayer;
        return r == null ? null : r.scene();
    }

    /** The splash line shown, which the real title screen must show too, or null. */
    public static String splashText() {
        Scene s = scene();
        return s == null || splashChoice < 0 ? null : s.splashes.get(splashChoice).text;
    }

    /** The loading screen is gone: the real title screen draws from the next frame. FML's window renderer closes. */
    public static void handedOver(boolean closeFml) {
        mark("instant.handover");
        clearOverrideMarker();
        state = "handed over";
        InstantWindow w = window;
        if (w != null) {
            log("early screens handed over; " + w.waited());
            w.closeFml(closeFml);
        }
    }

    /**
     * Replays the frame the player would see now with the game's own inputs (yaw, splash clock, hovered button) into
     * the replay target, reads both images and compares their colour, ignoring the bar rows. Returns {diff pixels,
     * x0, y0, x1, y1} or null when there is nothing to compare.
     */
    public static int[] proof(int gameFramebuffer, int hovered, float yaw, long millis, long wallMillis) {
        Replayer r = replayer;
        if (r == null) {
            return null;
        }
        Scene s = r.scene();
        Replayer.Saved saved = new Replayer.Saved(r.unitsUsed());
        try {
            ByteBuffer game = Replayer.readPixels(gameFramebuffer, s.fbW, s.fbH);
            Replayer.Params p = new Replayer.Params();
            p.frame = hovered >= 0 && hovered < s.widgets.size() ? 1 + hovered : 0;
            p.yaw = yaw;
            p.millis = millis;
            p.wallMillis = wallMillis;
            p.splash = splashChoice;
            r.render(p);
            ByteBuffer ours = Replayer.readPixels(r.framebuffer0(), s.fbW, s.fbH);
            int[] box = new int[4];
            int diff = Replayer.compare(game, ours, s.fbW, s.fbH, 0, box); // no bar rows to skip any more
            lastGame = game;
            lastOurs = ours;
            return new int[]{diff, box[0], box[1], box[2], box[3]};
        } finally {
            saved.restore();
        }
    }

    private static ByteBuffer lastGame, lastOurs;

    /**
     * An early menu handed over to the real screens while loading still ran: the early menus go, the early title stays
     * to cover the real one until loading is done (see InstantHome.coverTitle). False when there is no early title.
     */
    public static boolean keepTitleOnly() {
        Nav n = nav;
        nav = null;
        if (n != null && n.onboardingFinished) {
            onboardingDoneEarly = true;
        }
        if (n != null) {
            try {
                n.delete();
            } catch (Throwable ignored) {
                // the context goes on with the game
            }
        }
        return replayer != null && window != null;
    }

    /**
     * The early title drawn over the real one at this real frame's inputs (panorama angle, splash and blink time, the
     * cursor's hover): the same picture, with the item icons the real title cannot draw while models still load.
     */
    public static boolean coverTitle(int drawFramebuffer, float yaw, long millis, long wallMillis) {
        InstantWindow w = window;
        if (w == null || replayer == null || nav != null) {
            return false;
        }
        Replayer.Saved saved = new Replayer.Saved(16);
        try {
            Replayer r = w.fitToWindow();
            if (r == null) {
                return false;
            }
            input(w.windowHandle());
            Replayer.Params p = params();
            if (!Float.isNaN(yaw)) {
                p.yaw = yaw;
            }
            if (millis >= 0) {
                p.millis = millis;
            }
            p.wallMillis = wallMillis;
            p.queued = -1;
            r.render(p);
            w.blit(r, drawFramebuffer);
            return true;
        } catch (Throwable t) {
            log("early title cover failed: " + t);
            return false;
        } finally {
            saved.restore();
        }
    }

    /** Writes the last compared pair (real frame, replay) as PNGs next to the recording, for a look at what differed. */
    public static void dumpProof() {
        Scene s = scene();
        if (s == null || lastGame == null) {
            return;
        }
        try {
            Files.createDirectories(dir);
            org.lwjgl.stb.STBImageWrite.stbi_flip_vertically_on_write(true);
            org.lwjgl.stb.STBImageWrite.stbi_write_png(dir.resolve("proof-real.png").toString(), s.fbW, s.fbH, 4, lastGame, s.fbW * 4);
            org.lwjgl.stb.STBImageWrite.stbi_write_png(dir.resolve("proof-replay.png").toString(), s.fbW, s.fbH, 4, lastOurs, s.fbW * 4);
            org.lwjgl.stb.STBImageWrite.stbi_flip_vertically_on_write(false);
        } catch (Throwable t) {
            log("could not write the proof images: " + t);
        }
    }

    /** Frees the replay (after the proof). */
    public static void release() {
        InstantWindow w = window;
        replayer = null;
        Nav n = nav;
        nav = null;
        if (n != null && n.onboardingFinished) {
            onboardingDoneEarly = true;
        }
        if (n != null) {
            try {
                n.delete();
            } catch (Throwable ignored) {
                // the context goes on with the game
            }
        }
        if (w != null) {
            w.releaseReplay();
        }
    }

    /** The hand-over did not match: forget the recording so the next launch uses FML's window until a new one is proven. */
    public static void proofFailed(String why) {
        state = "hand-over differed (" + why + "), recording dropped";
        try {
            Files.deleteIfExists(dir.resolve("scene.bin"));
        } catch (IOException ignored) {
            // next launch's fingerprint check still guards
        }
    }

    public static void proofPassed() {
        state = "hand-over identical";
    }

    // ---------------------------------------------------------------- recording

    public static Path dir() {
        return dir;
    }

    public static GlCapture startCapture(int framebuffer) {
        return new GlCapture(framebuffer);
    }

    /**
     * Writes the scene next to the live one, reads it back, replays its plain frame in this GL context and compares
     * with the pixels the game drew for it. Only an identical image replaces the live recording. Returns null when
     * saved, else the reason it was not.
     */
    public static String saveVerified(Scene s, ByteBuffer basePixels, long baseMillis, float baseYaw, int baseSplash) {
        Path pending = dir.resolve("scene.pending");
        try {
            s.write(pending);
            Scene back = Scene.read(pending);
            if (back == null) {
                return "written recording did not read back";
            }
            back.inflateTextures();
            Replayer.Params p = new Replayer.Params();
            p.frame = 0;
            p.yaw = baseYaw;
            p.millis = baseMillis;
            p.wallMillis = 0; // the recording passes pinned NeoForge's blinking mark to its first look
            p.splash = baseSplash;
            // Big textures cut to what the draws sample, when the replay stays identical with the cut (else uncut).
            int cut = Scene.cropTextures(back);
            String fail = selfTest(back, p, basePixels, false);
            if (fail != null && cut > 0) {
                back = Scene.read(pending);
                back.inflateTextures();
                cut = 0;
                fail = selfTest(back, p, basePixels, false);
            }
            if (fail != null) {
                return fail + " in the replay self-test";
            }
            if (cut > 0) {
                back.write(pending);
            }
            Files.move(pending, dir.resolve("scene.bin"), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            clearOverrideMarker();
            return null;
        } catch (Throwable t) {
            return "save failed: " + t;
        } finally {
            try {
                Files.deleteIfExists(pending);
            } catch (IOException ignored) {
                // left for the next save
            }
        }
    }

    /**
     * Replays {@code s} with {@code p} in this GL context (into a target cleared first when {@code clear}) and compares
     * it with {@code want}: null when identical, else what differed.
     */
    private static String selfTest(Scene s, Replayer.Params p, ByteBuffer want, boolean clear) {
        Replayer.Saved saved = new Replayer.Saved(16);
        Replayer r = new Replayer(s);
        try {
            r.init();
            if (clear) {
                org.lwjgl.opengl.GL32C.glBindFramebuffer(org.lwjgl.opengl.GL32C.GL_FRAMEBUFFER, r.framebuffer0());
                org.lwjgl.opengl.GL32C.glViewport(0, 0, s.fbW, s.fbH);
                org.lwjgl.opengl.GL32C.glDisable(org.lwjgl.opengl.GL32C.GL_SCISSOR_TEST);
                org.lwjgl.opengl.GL32C.glColorMask(true, true, true, true);
                org.lwjgl.opengl.GL32C.glDepthMask(true);
                org.lwjgl.opengl.GL32C.glClearColor(0f, 0f, 0f, 0f);
                org.lwjgl.opengl.GL32C.glClearDepth(1.0);
                org.lwjgl.opengl.GL32C.glClear(org.lwjgl.opengl.GL32C.GL_COLOR_BUFFER_BIT | org.lwjgl.opengl.GL32C.GL_DEPTH_BUFFER_BIT);
            }
            r.render(p);
            ByteBuffer ours = Replayer.readPixels(r.framebuffer0(), s.fbW, s.fbH);
            int[] box = new int[4];
            int diff = Replayer.compare(want, ours, s.fbW, s.fbH, 0, box);
            return diff == 0 ? null : diff + " pixels differ (" + box[0] + "," + box[1] + " to " + box[2] + "," + box[3] + ")";
        } finally {
            r.delete();
            saved.restore();
        }
    }

    public static void recorded(String what) {
        if (!"showing".equals(state) && !state.startsWith("hand-over")) {
            state = what;
        }
        log(what);
    }

    // ---------------------------------------------------------------- report

    public static String status() {
        return state;
    }

    public static boolean wasSelected() {
        return selected;
    }

    public static void log(String msg) {
        LOG.info(msg);
    }
}
