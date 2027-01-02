package rip.antimatter.early;

import java.util.List;

/** Both menu lifetimes share the same strip geometry, category rules and handover state. */
public final class VideoTabs {
    /** The simplest page first. The last one is a small button with only an icon, at the right end after {@link #GAP}. */
    public static final List<String> NAMES = List.of("Basic", "Display", "Graphics", "Effects & GUI", "Advanced");
    public static final List<Integer> WIDTHS = List.of(62, 66, 70, 84, 20);
    public static final int GAP = 8;

    /** How far apart the rows are. */
    public static final int ROW = 25;

    /** With GUI Scale on Auto the window is low on every monitor, and the first page still has to fit. Its nine rows need this much height of the list. */
    public static boolean low(int height) {
        return height < 4 + 9 * ROW;
    }

    /**
     * In a low window, and the one the game starts with is low, the rows stand closer: seven of them, never less than one line apart. The first page goes without its headings there, and the
     * presets keep their size.
     */
    public static int row(int height) {
        return low(height) ? Math.clamp((height - 4) / 7, 21, 22) : ROW;
    }
    public static final List<String> GROUPS = List.of("Frame pacing", "Terrain & light", "Rendering & HUD",
            "Loading & menus", "Simulation", "Memory", "Diagnostics", "Fine tuning");
    public record View(int tab, String query, int groups, double scroll, boolean focus) {}

    /** Extend the middle of a wide control once. Repeating it also repeats the inset shading. */
    public static boolean continuousTrack(String sprite) {
        return switch (sprite) {
            case "widget/slider", "widget/slider_highlighted",
                 "widget/button", "widget/button_highlighted", "widget/button_disabled" -> true;
            default -> false;
        };
    }

    public static int group(String id) {
        if (id.equals("hud") || id.startsWith("probe") || id.endsWith(".probe") || id.equals("sim.stats") || id.startsWith("check.")) return 6;
        int dot = id.indexOf('.');
        return switch (dot < 0 ? id : id.substring(0, dot)) {
            case "syncTrim", "msf", "mouse", "pacing", "frame", "threads", "drc", "present" -> 0;
            case "terrain", "light", "chunks" -> 1;
            case "animTex", "boot", "world", "join", "ui", "quit" -> 3;
            case "sim", "worldgen", "events", "tick" -> 4;
            case "mem", "gc" -> 5;
            default -> 2;
        };
    }

    /** Text left inset and vertical offset of a heading inside its 20 pixel row. */
    public static final int HEADING_TEXT_Y = 6;

    /** The first row of the Advanced page. */
    public static final String BENCHMARK = "Run Benchmark";

    /** Sections of the pages ({@link VideoPages}). */
    public static final String PRESETS = "Presets", GENERAL = "General", FRAME_RATE = "Frame Rate", SCREEN = "Screen", RESOLUTION = "Render Resolution", QUALITY = "Quality", LAND = "Distant Land", SHADER_PACKS = "Shader Packs",
            CULLING = "Culling", EFFECTS = "Effects", MENUS = "Menus", ON_SCREEN = "On Screen", RENDERING = "Rendering", FEATURES = "Antimatter Features";

    private VideoTabs() {}
}
