package ee.vance.antimatter.early;

import net.neoforged.fml.loading.FMLPaths;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * The real Options and Video Settings screens as the game last built them (screens.txt, written by the game side's
 * ScreenExtras on the title once loading is done): every widget with its place or row, kind, text and the option or
 * text key it stands for. The early screens replay modded rows when the mod list still matches. Video tabs always
 * use the current layout, including on the first launch.
 */
final class NavScreens {
    /**
     * One widget. {@code fx}/{@code fy}: how x and y follow the screen size, {a, b, cap}: {@code quarter(size, a) + b},
     * capped from above when cap is not {@link #NONE}; null when not learned (then only the recorded size places it).
     */
    record Item(int x, int y, int w, int h, int[] fx, int[] fy, String kind, boolean active, double value, String key, String text) {
        boolean anchored() {
            return fx != null && fy != null;
        }

        int xAt(int width, int recW) {
            return width == recW || fx == null ? x : at(fx, width);
        }

        int yAt(int height, int recH) {
            return height == recH || fy == null ? y : at(fy, height);
        }

        private static int at(int[] f, int size) {
            int v = Scene.quarter(size, f[0]) + f[1];
            return f[2] == NONE ? v : Math.min(f[2], v);
        }
    }

    static final int NONE = Integer.MIN_VALUE;

    final List<Item> options = new ArrayList<>();
    int guiW, guiH;
    final List<List<Item>> video = new ArrayList<>();

    private static NavScreens cached;
    private static boolean loaded;

    private NavScreens() {
    }

    /** The recorded screens when they fit this launch's mods, else null (the reason is logged once). */
    static synchronized NavScreens get() {
        if (!loaded) {
            loaded = true;
            String why;
            try {
                cached = read();
                why = cached != null ? null : "none recorded yet (recorded on the title once loading is done)";
            } catch (Mismatch m) {
                why = m.getMessage();
            } catch (Throwable t) {
                why = "unreadable: " + t;
            }
            if (cached != null) {
                long fromMods = cached.options.stream().filter(i -> !known(i.key())).count();
                for (List<Item> r : cached.video) {
                    fromMods += r.stream().filter(i -> !known(i.key())).count();
                }
                Instant.log("early Options screens: recorded layout, Options " + cached.options.size() + " widgets, Video Settings "
                        + cached.video.size() + " rows, " + fromMods + " widgets the early side draws as recorded (mods' and Antimatter's own)");
            } else {
                Instant.log("early Options screens: built-in vanilla layout, " + why);
            }
        }
        return cached;
    }

    /** Keys the early menus have working widgets for (anything else is drawn as recorded and its click queues). */
    private static boolean known(String key) {
        return key.startsWith("options.") || key.startsWith("gui.") || key.startsWith("controls.") || key.startsWith("option:options.");
    }

    static final class Mismatch extends Exception {
        Mismatch(String why) {
            super(why, null, false, false);
        }
    }

    private static NavScreens read() throws Exception {
        Path dir = Instant.dir();
        Path f = dir == null ? null : dir.resolve("screens.txt");
        if (f == null || !Files.isRegularFile(f)) {
            return null;
        }
        return parse(Files.readAllLines(f), currentMods());
    }

    static NavScreens parse(List<String> lines, TreeSet<String> now) throws Mismatch {
        if (lines.isEmpty() || !lines.getFirst().equals(Instant.SCREENS_HEADER)) {
            throw new Mismatch("recorded by another version or missing header");
        }
        NavScreens s = new NavScreens();
        TreeSet<String> mods = null;
        for (String line : lines) {
            String[] p = line.split("\t", -1);
            switch (p[0]) {
                case "mods" -> {
                    mods = new TreeSet<>();
                    for (int i = 1; i < p.length; i++) {
                        if (!p[i].isEmpty()) {
                            mods.add(Instant.modStem(p[i]));
                        }
                    }
                }
                case "gui" -> {
                    s.guiW = i(p[1]);
                    s.guiH = i(p[2]);
                }
                case "options" -> s.options.add(new Item(i(p[2]), i(p[3]), i(p[4]), i(p[5]), f(p[6]), f(p[7]),
                        p[8], Boolean.parseBoolean(p[9]), d(p[10]), p[11], p[12]));
                case "video" -> {
                    int row = i(p[1]);
                    while (s.video.size() <= row) {
                        s.video.add(new ArrayList<>());
                    }
                    s.video.get(row).add(new Item(0, 0, i(p[3]), 20, null, null, p[4], Boolean.parseBoolean(p[5]), d(p[6]), p[7], p[8]));
                }
                default -> {
                }
            }
        }
        if (mods == null || !mods.equals(now)) {
            TreeSet<String> added = new TreeSet<>(now), gone = mods == null ? new TreeSet<>() : new TreeSet<>(mods);
            if (mods != null) {
                added.removeAll(mods);
            }
            gone.removeAll(now);
            throw new Mismatch("the mods changed since they were recorded" + (added.isEmpty() ? "" : ", added " + added)
                    + (gone.isEmpty() ? "" : ", removed " + gone) + " (recorded again at this launch's title)");
        }
        s.shaderPacks = mods.contains("antimatter-shaders");
        // Cached layouts can predate the unified tabs. Rebuild our own shortcuts in Nav.
        boolean oldSlot = s.options.stream().anyMatch(item -> item.key().equals("options.telemetry"));
        s.options.removeIf(item -> owned(item) && (oldSlot || !item.key().equals("Shader Packs...")));
        s.video.forEach(row -> row.removeIf(NavScreens::owned));
        s.video.removeIf(List::isEmpty);
        return s;
    }

    boolean shaderPacks;

    private static boolean owned(Item item) {
        return switch (item.key()) {
            case Instant.SETTINGS_BUTTON, "Antimatter...", "Overlay...", "antimatter_shaders.button", "Shader Packs...",
                    "option:antimatter.options.fpsOverlay", "option:antimatter.options.frameGeneration",
                    "option:antimatter.options.fogCull" -> true;
            default -> false;
        };
    }

    /** Mod jars by name up to their version, Antimatter's own left out (as the game side writes them). */
    static TreeSet<String> currentMods() throws Exception {
        TreeSet<String> s = new TreeSet<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(FMLPaths.MODSDIR.get(), "*.jar")) {
            for (Path p : ds) {
                String stem = Instant.modStem(p.getFileName().toString());
                if (!stem.toLowerCase(Locale.ROOT).equals("antimatter")) {
                    s.add(stem);
                }
            }
        }
        return s;
    }

    /** True when the recorded Options screen can be placed at this GUI size: the recorded size, or every widget anchored. */
    boolean optionsPlaceable(int width, int height) {
        return !options.isEmpty() && (width == guiW && height == guiH || options.stream().allMatch(Item::anchored));
    }

    private static int i(String s) {
        return Integer.parseInt(s.trim());
    }

    private static int[] f(String s) {
        if (s.equals("-")) {
            return null;
        }
        String[] p = s.split(",");
        return new int[]{i(p[0]), i(p[1]), p[2].equals("-") ? NONE : i(p[2])};
    }

    private static double d(String s) {
        return s.isBlank() ? 0 : Double.parseDouble(s.trim());
    }
}
