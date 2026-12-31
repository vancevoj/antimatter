package ee.vance.antimatter.early;

import java.util.Map;
import java.util.function.Consumer;

/** The window with the title from the first moment is made by the start package on this version; here only its default, and what the menus behind the title ({@link Menus}) ask for. */
public final class Instant {
    public static final boolean DEFAULT_ON = on(System.getProperty("os.name", ""));
    public static final boolean NAV_DEFAULT_ON = DEFAULT_ON;
    private Instant() { }
    /** Only where it was seen to work from the first picture to the live title: Linux, and Windows 11 with Intel graphics (early click, close, resize, OpenGL, full screen). Not on macOS, nobody has seen it there. NEOFORGE: the same word as in neo/early/EarlyChoice, which cannot see this class. */
    private static final boolean NEOFORGE = true;
    static boolean on(String system) { return (system.startsWith("Linux") || system.startsWith("Windows")) && (NEOFORGE || Instant.class.getClassLoader().getResource("net/neoforged/fml/loading/FMLLoader.class") == null); }

    static Consumer<String> log = s -> System.out.println("[Antimatter] " + s);
    static float spin, bar;

    static void log(String s) { log.accept(s); }

    static float spin() { return spin; }

    /** How far the loading is, 0 to 1. */
    static float bar() { return bar; }

    static void pausePanorama(boolean pause) { }

    static void navNote(String s) { }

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

    /** What the real screens need to go on where the early ones stopped: open screens, changed options, the selected line, what the player asked for. */
    public record NavHandOver(String path, Map<String, String> options, String select, String action, String arg, String click, VideoTabs.View video, Map<String, String> videoEdits) {
    }
}
