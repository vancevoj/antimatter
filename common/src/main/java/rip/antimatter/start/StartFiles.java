package rip.antimatter.start;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The game's files before the game is there: the player's resource packs from the top one down, then the downloaded
 * assets, then the game's own jar. Also options.txt as plain lines.
 */
final class StartFiles {
    private static final Pattern NAME = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");

    private final Path objects, more;
    private final String index;
    private final List<Pack> packs = new ArrayList<>();
    private final Map<String, String> options = new TreeMap<>();

    /** One resource pack: a folder or a zip. Newer packs keep changes for some versions in folders of their own (overlays). */
    private static final class Pack {
        final Path folder;
        final ZipFile zip;
        final List<String> roots = new ArrayList<>();

        Pack(Path p, int format) throws IOException {
            folder = Files.isDirectory(p) ? p : null;
            zip = folder == null ? new ZipFile(p.toFile()) : null;
            byte[] meta = read("pack.mcmeta");
            if (meta != null) for (String o : overlays(new String(meta, StandardCharsets.UTF_8), format)) roots.addFirst(o + "/");
            roots.add("");
        }

        /** Names of the overlay folders that hold for this version of the game, in the order of the file (a later one wins). */
        private static List<String> overlays(String meta, int format) {
            List<String> out = new ArrayList<>();
            Object all = StartJson.at(StartJson.parse(meta), "overlays", "entries");
            if (!(all instanceof List<?> entries)) return out;
            for (Object e : entries) {
                if (!(StartJson.at(e, "directory") instanceof String dir)) continue;
                int[] r = {bound(StartJson.at(e, "min_format"), 0), bound(StartJson.at(e, "max_format"), Integer.MAX_VALUE)};
                Object f = StartJson.at(e, "formats");
                if (r[0] == 0 && r[1] == Integer.MAX_VALUE && f != null) r = f instanceof Map<?, ?> m ? new int[]{bound(m.get("min_inclusive"), 0), bound(m.get("max_inclusive"), Integer.MAX_VALUE)}
                        : f instanceof List<?> l && l.size() == 2 ? new int[]{bound(l.get(0), 0), bound(l.get(1), Integer.MAX_VALUE)} : new int[]{bound(f, 0), bound(f, 0)};
                if (format >= r[0] && format <= r[1]) out.add(dir);
            }
            return out;
        }

        private static int bound(Object o, int none) {
            return o instanceof Double d ? d.intValue() : o instanceof List<?> l && !l.isEmpty() && l.getFirst() instanceof Double d ? d.intValue() : none;
        }

        byte[] read(String name) throws IOException {
            if (folder != null) {
                Path p = folder.resolve(name);
                return Files.isRegularFile(p) ? Files.readAllBytes(p) : null;
            }
            ZipEntry e = zip.getEntry(name);
            if (e == null) return null;
            try (InputStream in = zip.getInputStream(e)) {
                return in.readAllBytes();
            }
        }

        byte[] asset(String path) throws IOException {
            for (String r : roots) {
                byte[] b = read(r + "assets/" + path);
                if (b != null) return b;
            }
            return null;
        }
    }

    /** more: a jar of the loader whose pictures and texts the title uses, or null. */
    StartFiles(Path game, Path packFolder, Path assets, String assetIndex, Path more) {
        Path o = game.resolve("options.txt");
        try {
            if (Files.isRegularFile(o)) for (String l : Files.readString(o, StandardCharsets.UTF_8).split("\\R")) {
                int i = l.indexOf(':');
                if (i > 0) options.put(l.substring(0, i), l.substring(i + 1));
            }
        } catch (IOException | RuntimeException unreadable) {
            options.clear();
        }
        objects = assets.resolve("objects");
        this.more = more;
        String text = "";
        try {
            text = Files.readString(assets.resolve("indexes").resolve(assetIndex + ".json"), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException none) {
            // then only the jar
        }
        index = text;
        List<String> chosen = strings(option("resourcePacks", "[]"));
        int format = packFormat();
        for (int i = chosen.size() - 1; i >= 0; i--) {   // the last one named lies on top
            String id = chosen.get(i);
            if (id.equals("vanilla")) continue;
            try {   // packs of the player, and those the game brings (high contrast, programmer art) as downloaded zips
                Path p = id.startsWith("file/") ? packFolder.resolve(id.substring(5)) : object("minecraft/resourcepacks/" + id + ".zip");
                if (p != null) packs.add(new Pack(p, format));
            } catch (IOException | RuntimeException broken) {
                StartLog.log("resource pack not readable: " + id);
            }
        }
    }

    private static int packFormat() {
        try (InputStream in = StartFiles.class.getResourceAsStream("/version.json")) {
            if (in == null) return 0;
            Object v = StartJson.at(StartJson.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)), "pack_version", "resource_major");
            return v instanceof Double d ? d.intValue() : 0;
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    String option(String key, String def) {
        String v = options.get(key);
        return v == null ? def : v.length() > 1 && v.startsWith("\"") && v.endsWith("\"") ? v.substring(1, v.length() - 1) : v;
    }

    /**
     * Whether the game will draw with Vulkan, by its own rules in this version: only when the player has chosen it. Default is OpenGL here, settings from before
     * {@link #GRAPHICS_RESET} lose their choice, and after a start that did not end well Vulkan is not tried again. What the program is started with counts before all that.
     */
    boolean vulkan(String forced) {
        if (forced != null) return forced.equalsIgnoreCase("vulkan");
        return option("preferredGraphicsBackend", "default").equals("vulkan") && number("version", 0) >= GRAPHICS_RESET && on("startedCleanly", true);
    }

    private static final int GRAPHICS_RESET = 4892;

    /** What the player has just chosen in a menu. */
    void set(String key, String value) {
        options.put(key, value);
    }

    boolean on(String key, boolean def) {
        return Boolean.parseBoolean(option(key, Boolean.toString(def)));
    }

    int number(String key, int def) {
        try {
            return Integer.parseInt(option(key, "").trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** The texts in a list written as JSON. */
    private static List<String> strings(String json) {
        List<String> out = new ArrayList<>();
        Matcher m = NAME.matcher(json);
        while (m.find()) out.add(StartJson.plain(m.group(1)));
        return out;
    }

    /** "minecraft/textures/...": the file the game would use, or null. */
    byte[] asset(String path) {
        try {
            for (Pack p : packs) {
                byte[] b = p.asset(path);
                if (b != null) return b;
            }
            byte[] b = downloaded(path);
            if (b == null) b = jar("assets/" + path);
            return b != null || path.startsWith("minecraft/") ? b : loaders(path);
        } catch (IOException | RuntimeException e) {
            StartLog.log("not readable: " + path + ": " + e);
            return null;
        }
    }

    /** The same path in everything that has it, the lowest first: the game's own, then the packs upwards. */
    List<byte[]> all(String path) {
        List<byte[]> out = new ArrayList<>();
        try {
            byte[] own = downloaded(path);
            if (own == null) own = jar("assets/" + path);
            if (own != null) out.add(own);
            for (int i = packs.size() - 1; i >= 0; i--) {
                byte[] b = packs.get(i).asset(path);
                if (b != null) out.add(b);
            }
        } catch (IOException | RuntimeException e) {
            StartLog.log("not readable: " + path + ": " + e);
        }
        return out;
    }

    String text(String path) {
        byte[] b = asset(path);
        return b == null ? null : new String(b, StandardCharsets.UTF_8);
    }

    private static byte[] jar(String name) throws IOException {
        try (InputStream in = StartFiles.class.getClassLoader().getResourceAsStream(name)) {
            return in == null ? null : in.readAllBytes();
        }
    }

    private byte[] downloaded(String path) throws IOException {
        Path f = object(path);
        return f == null ? null : Files.readAllBytes(f);
    }

    /** The downloaded file the list names for this path, or null. */
    private Path object(String path) {
        int i = index.indexOf('"' + path + '"');
        if (i < 0) return null;
        int a = index.indexOf('"', index.indexOf(':', index.indexOf("\"hash\"", i)) + 1) + 1;
        String hash = index.substring(a, index.indexOf('"', a));
        Path f = objects.resolve(hash.substring(0, 2)).resolve(hash);
        return Files.isRegularFile(f) ? f : null;
    }

    /** A file of the loader's own jar. */
    byte[] loaders(String path) {
        if (more == null) return null;
        try (ZipFile z = new ZipFile(more.toFile())) {
            ZipEntry e = z.getEntry("assets/" + path);
            if (e == null) return null;
            try (InputStream in = z.getInputStream(e)) {
                return in.readAllBytes();
            }
        } catch (IOException e) {
            return null;
        }
    }

    void close() {
        for (Pack p : packs) if (p.zip != null) try {
            p.zip.close();
        } catch (IOException ignored) {
            // only read from
        }
    }
}
