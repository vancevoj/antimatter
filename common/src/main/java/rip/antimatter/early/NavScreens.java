package rip.antimatter.early;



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
    static final class Item {
        private final int x;
        private final int y;
        private final int w;
        private final int h;
        private final int[] fx;
        private final int[] fy;
        private final String kind;
        private final boolean active;
        private final double value;
        private final String key;
        private final String text;

        public Item(int x, int y, int w, int h, int[] fx, int[] fy, String kind, boolean active, double value, String key, String text) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.fx = fx;
            this.fy = fy;
            this.kind = kind;
            this.active = active;
            this.value = value;
            this.key = key;
            this.text = text;
        }

        public int x() { return x; }
        public int y() { return y; }
        public int w() { return w; }
        public int h() { return h; }
        public int[] fx() { return fx; }
        public int[] fy() { return fy; }
        public String kind() { return kind; }
        public boolean active() { return active; }
        public double value() { return value; }
        public String key() { return key; }
        public String text() { return text; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Item)) return false;
            Item that = (Item) value;
            return this.x == that.x
                    && this.y == that.y
                    && this.w == that.w
                    && this.h == that.h
                    && java.util.Objects.equals(this.fx, that.fx)
                    && java.util.Objects.equals(this.fy, that.fy)
                    && java.util.Objects.equals(this.kind, that.kind)
                    && this.active == that.active
                    && java.util.Objects.equals(this.value, that.value)
                    && java.util.Objects.equals(this.key, that.key)
                    && java.util.Objects.equals(this.text, that.text);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.x, this.y, this.w, this.h, this.fx, this.fy, this.kind, this.active, this.value, this.key, this.text);
        }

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
            int v = size * f[0] / 4 + f[1];
            return f[2] == NONE ? v : Math.min(f[2], v);
        }
    }

    static final int NONE = Integer.MIN_VALUE;

    final List<Item> options = new ArrayList<>();
    int guiW, guiH;
    final List<List<Item>> video = new ArrayList<>();

    private static NavScreens cached;
    private static boolean loaded;

    NavScreens() {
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
        if (lines.isEmpty() || !lines.get(0).equals(Instant.SCREENS_HEADER)) {
            throw new Mismatch("recorded by another version or missing header");
        }
        NavScreens s = new NavScreens();
        TreeSet<String> mods = null;
        for (String line : lines) {
            String[] p = line.split("\t", -1);
            switch (p[0]) {
                case "mods": {
                    mods = new TreeSet<>();
                    for (int i = 1; i < p.length; i++) {
                        if (!p[i].isEmpty()) {
                            mods.add(Instant.modStem(p[i]));
                        }
                    }
                    break;
                }
                case "gui": {
                    s.guiW = i(p[1]);
                    s.guiH = i(p[2]);
                    break;
                }
                case "options":
                    s.options.add(new Item(i(p[2]), i(p[3]), i(p[4]), i(p[5]), f(p[6]), f(p[7]),
                        p[8], Boolean.parseBoolean(p[9]), d(p[10]), p[11], p[12])); break;
                case "video": {
                    int row = i(p[1]);
                    while (s.video.size() <= row) {
                        s.video.add(new ArrayList<>());
                    }
                    s.video.get(row).add(new Item(0, 0, i(p[3]), 20, null, null, p[4], Boolean.parseBoolean(p[5]), d(p[6]), p[7], p[8]));
                    break;
                }
                default: {
                    break;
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
        switch (item.key()) {
            case Instant.SETTINGS_BUTTON: case "Antimatter...": case "Overlay...": case "antimatter_shaders.button": case "Shader Packs...": case "option:antimatter.options.fpsOverlay": case "option:antimatter.options.frameGeneration": case "option:antimatter.options.fogCull": return true;
            default: return false;
        }
    }

    /** Mod jars by name up to their version, Antimatter's own left out (as the game side writes them). */
    static TreeSet<String> currentMods() throws Exception {
        TreeSet<String> s = new TreeSet<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(Instant.gameDir().resolve("mods"), "*.jar")) {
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
        return s.trim().isEmpty() ? 0 : Double.parseDouble(s.trim());
    }
}
