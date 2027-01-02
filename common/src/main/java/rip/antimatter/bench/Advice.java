package rip.antimatter.bench;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/** What somebody can do about a slow game, from what the tests have found: one thing, the one that helps most. */
final class Advice {
    /** Below this many FPS in a test the game counts as slow. */
    private static final double SLOW = 60;
    /** And below this many in its slowest hundredth it stutters. */
    private static final double STUTTER = 30;
    private static final double MEMORY = .1, MOD = .25, GRAPHICS = .7;

    private Advice() {
    }

    /** One sentence or two, or null where the game is fast enough or nothing stands out. {@code name}: what a mod is called. */
    static String of(List<Map<String, Object>> tests, double heapGiB, double ramGiB, int distance, UnaryOperator<String> name) {
        Map<String, Object> slowest = null;
        for (Map<String, Object> t : tests) if (number(t, "fps") > 0 && (slowest == null || number(t, "fps") < number(slowest, "fps"))) slowest = t;
        if (slowest == null) return null;
        if (number(slowest, "fps") >= SLOW) return stutter(tests, heapGiB, ramGiB);
        double memory = 0;
        for (Map<String, Object> t : tests) if (number(t, "wallSeconds") > 0) memory = Math.max(memory, number(t, "gcMs") / 1000 / number(t, "wallSeconds"));
        if (memory >= MEMORY) {
            return "Minecraft spends " + percent(memory) + " of the time making room in its memory. " + room(heapGiB, ramGiB);
        }
        if (slowest.get("modTime") instanceof List<?>) for (Object o : (List<?>) slowest.get("modTime")) {
            if (!(o instanceof Map<?, ?>)) continue;
            Map<?, ?> m = (Map<?, ?>) o;
            if (!(m.get("id") instanceof String) || !(m.get("share") instanceof Number)) continue;
            String id = (String) m.get("id");
            Number share = (Number) m.get("share");
            if (id.startsWith("antimatter") || share.doubleValue() < MOD) continue;   // Antimatter draws the world in Minecraft's place
            return name.apply(id) + " takes " + percent(share.doubleValue()) + " of the time in the slowest test (" + slowest.get("name") + "). Look for a newer version of it or play without it.";
        }
        if (number(slowest, "graphicsBound") >= GRAPHICS) {
            return "Your graphics card is the limit. " + (distance > 12 ? "A Render Distance of 12 instead of " + distance + " helps most." : "A lower Render Scale helps most.");
        }
        return null;
    }

    /** The frame rate is fine, but single frames take long: what most of those in the worst test had in common. */
    private static String stutter(List<Map<String, Object>> tests, double heapGiB, double ramGiB) {
        Map<String, Object> worst = null;
        for (Map<String, Object> t : tests) if (number(t, "low1") > 0 && (worst == null || number(t, "low1") < number(worst, "low1"))) worst = t;
        if (worst == null || number(worst, "low1") >= STUTTER) return null;
        double half = number(worst, "longFrames") / 2, screen = number(worst, "longAtScreen");
        if (half < 1) return null;
        if (number(worst, "longCollector") > half) return "The game stutters because it has to make room in its memory. " + room(heapGiB, ramGiB);
        if (screen > half) return "The game stutters because frames wait for the graphics driver. Close other programs first. If that does not help, update the driver.";
        if (number(worst, "longWaiting") - screen > half) return "The game stutters because other programs use the processor at the same time. Close those you do not need.";
        if (number(worst, "longGraphics") > half) return "The game stutters because single frames are too much for your graphics card. A lower Render Distance helps most.";
        return null;
    }

    private static String room(double heapGiB, double ramGiB) {
        int more = (int) Math.ceil(heapGiB) + 2;
        return more <= ramGiB * .6 ? "Allow it " + more + " GB in your launcher." : "Close other programs or remove some mods.";
    }

    private static String percent(double share) {
        return Math.round(share * 100) + " %";
    }

    private static double number(Map<String, Object> row, String key) {
        return row.get(key) instanceof Number ? ((Number) row.get(key)).doubleValue() : 0;
    }
}
