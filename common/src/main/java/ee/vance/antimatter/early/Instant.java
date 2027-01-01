package ee.vance.antimatter.early;

import java.util.Map;
import java.util.function.Consumer;

/** The title and its menus work on the very same window the game takes over. */
public final class Instant {
    // The standard start shows the animated resource loader. The interactive title is opt-in.
    public static final boolean DEFAULT_ON = false;
    public static final boolean NAV_DEFAULT_ON = true;
    public static final String SETTINGS_BUTTON = "Advanced";
    public static final String SCREENS_HEADER = "screens\t4";
    static java.nio.file.Path game = java.nio.file.Path.of(".");
    static Map<String, String> preferences = Map.of();
    static boolean paused;
    static String lastMenu = "";

    private Instant() { }

    public static java.nio.file.Path dir() {
        return game.resolve("antimatter").resolve("1.20.1").resolve("title");
    }

    static String option(String key, String fallback) {
        return preferences.getOrDefault(key, fallback);
    }

    public static String modStem(String jar) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+?)[-_+]v?\\d").matcher(jar);
        return m.find() ? m.group(1) : jar.endsWith(".jar") ? jar.substring(0, jar.length() - 4) : jar;
    }

    static Consumer<String> log = s -> System.out.println("[Antimatter] " + s);
    static float spin, bar;

    static void log(String s) { log.accept(s); }

    static float spin() { return spin; }

    /** How far the loading is, 0 to 1. */
    static float bar() { return bar; }

    static void pausePanorama(boolean pause) { paused = pause; }

    static void navNote(String s) { lastMenu = s; }

    private static volatile String master = "1.0", ui = "1.0";

    /** Switches of the early Video Settings that change the window at once, until whoever works with the window takes them. */
    static final Map<String, Boolean> WISHES = new java.util.concurrent.ConcurrentHashMap<>();

    static void optionChanged(String key, String value) {
        if (key.equals("fullscreen") || key.equals("exclusiveFullscreen")) WISHES.put(key, value.equals("true"));
        if (key.equals("soundCategory_master")) master = value;
        else if (key.equals("soundCategory_ui")) ui = value;
        else return;
        EarlyClick.master(volume());
    }

    /** Buttons follow two sliders on this version: Master and UI. */
    private static String volume() {
        try {
            return Float.toString(Float.parseFloat(master.trim()) * Float.parseFloat(ui.trim()));
        } catch (NumberFormatException broken) {
            return "1.0";
        }
    }

    static void sound(VanillaTitle v, String masterVolume, String uiVolume, String device) {
        master = masterVolume;
        ui = uiVolume;
        EarlyClick.start(v, Map.of("soundCategory_master", volume(), "soundDevice", device));
    }

    /** Set once the game's own sounds are up: from then on it plays the clicks, so that none is heard twice. */
    public static volatile Runnable gameClick;

    /** The click of a button, at once: the game's own when its sounds are there, before that {@link EarlyClick}. */
    static void click() {
        Runnable g = gameClick;
        if (g == null) {
            EarlyClick.play();
            return;
        }
        try {
            g.run();
        } catch (RuntimeException | LinkageError silent) {
            // no sound rather than no click
        }
    }

    /** The game opens its sound device: ours closes first. */
    public static void realSoundStarting() {
        try {
            EarlyClick.stop();
        } catch (RuntimeException | LinkageError ignored) {
            // a device and context of its own; the game's do not depend on it
        }
    }

    /** Seconds since the program began. */
    static double now() {
        return (System.currentTimeMillis() - java.lang.management.ManagementFactory.getRuntimeMXBean().getStartTime()) / 1000.0;
    }

    public static float progress() { return bar; }

    public static boolean acceptsMenuInput() {
        Nav n = InstantWindow.menus();
        return n != null && n.active();
    }

    public static void navScroll(double lines) {
        Nav n = InstantWindow.menus();
        if (n != null) n.scroll(lines);
    }

    public static void navKey(int key, int action, int mods) {
        Nav n = InstantWindow.menus();
        if (n != null && action != 0) n.key(key, mods);
    }

    public static void navChar(int codepoint) {
        Nav n = InstantWindow.menus();
        if (n != null) n.chr(codepoint);
    }

    public static NavHandOver navHandOver() {
        Nav nav = InstantWindow.menus();
        if (nav == null) return null;
        synchronized (nav) {
            boolean queued = nav.queuedAction != null;
            String path = queued ? nav.queuedPath : nav.path();
            var options = nav.changedOptions();
            if (path.isEmpty() && options.isEmpty() && nav.videoEdits.isEmpty() && !queued) return null;
            return new NavHandOver(path, options, queued ? nav.queuedSelect : nav.currentSelection(), nav.queuedAction,
                    nav.queuedArg, nav.queuedClick, nav.videoView(), Map.copyOf(nav.videoEdits));
        }
    }

    /** What the real screens need to go on where the early ones stopped: open screens, changed options, the selected line, what the player asked for. */
    public record NavHandOver(String path, Map<String, String> options, String select, String action, String arg, String click, VideoTabs.View video, Map<String, String> videoEdits) {
    }
}
