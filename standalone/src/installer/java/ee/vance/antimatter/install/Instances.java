package ee.vance.antimatter.install;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/**
 * Antimatter as a game of its own ("instance") in Prism Launcher, MultiMC and PolyMC, which share one format: a folder with
 * instance.cfg (the player's settings), mmc-pack.json (what it is made of) and patches/ID.json for a part they do not know.
 * Minecraft itself stays theirs; Antimatter is one more part that names another game jar and another main class.
 */
final class Instances {
    private static final String UID = "ee.vance.antimatter";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private Instances() {
    }

    /** The folder of Antimatter for this Minecraft version, however the player renamed it, or where a new one goes. */
    static Path folder(Place place, String minecraft) {
        if (Files.isDirectory(place.instances)) {
            try (DirectoryStream<Path> all = Files.newDirectoryStream(place.instances)) {
                for (Path p : all) if (Files.isRegularFile(patch(p)) && Files.isDirectory(p.resolve("antimatter").resolve(minecraft))) return p;
            } catch (IOException unreadable) {
                // a new one then
            }
        }
        Path p = place.instances.resolve("Antimatter " + minecraft);
        // Our own half finished one has no instance.cfg yet; a folder with one belongs to the player.
        for (int i = 2; Files.exists(p.resolve("instance.cfg")); i++) p = place.instances.resolve("Antimatter " + minecraft + " (" + i + ")");
        return p;
    }

    private static Path patch(Path root) { return root.resolve("patches").resolve(UID + ".json"); }

    /**
     * Puts the finished game jar into the launcher. Worlds, mods, settings and everything the player changed in instance.cfg stay.
     * @param game  the patched game; it is moved away
     * @param json  Mojang's description of this version
     * @param more  libraries Antimatter needs and this Minecraft does not have, in Mojang's format, or null
     */
    static Path write(Place place, String minecraft, String version, Path game, Map<String, Object> json, List<Object> more, byte[] icon) throws Exception {
        Path root = folder(place, minecraft), libraries = root.resolve("libraries");
        Files.createDirectories(libraries);
        Files.createDirectories(root.resolve("patches"));
        // A name of its own for every build: the jar of a game that is running cannot be replaced on Windows.
        String jar = "antimatter-game-" + minecraft + "-" + hash(game) + ".jar";
        Files.move(game, libraries.resolve(jar), StandardCopyOption.REPLACE_EXISTING);

        Map<String, Object> requires = map("uid", "net.minecraft", "equals", minecraft);
        Map<String, Object> main = map("name", "ee.vance.antimatter:game:" + minecraft, "MMC-hint", "local", "MMC-filename", jar, "MMC-displayname", "Antimatter for Minecraft " + minecraft);
        List<Object> jvm = new ArrayList<Object>();
        jvm.add("-Dantimatter.version=" + version);
        // The game runs in the folder of its worlds, next to "antimatter". The file is made after the first game: only the launcher knows the class path here.
        if (ClassArchive.known()) jvm.addAll(ClassArchive.flags("../antimatter/" + minecraft + "/classes.jsa"));
        jvm.addAll(flags(json, "jvm"));
        Map<String, Object> patch = map("formatVersion", new Json.Number("1"), "uid", UID, "name", "Antimatter", "version", version, "type", "release", "order", new Json.Number("10"),
                "requires", list(requires), "mainClass", "ee.vance.antimatter.plain.PlainMain", "mainJar", main, "+jvmArgs", jvm);
        if (more != null && !more.isEmpty()) patch.put("libraries", more);
        write(patch(root), Json.write(patch));

        Path pack = root.resolve("mmc-pack.json");
        Map<String, Object> parts = null;
        if (Files.isRegularFile(pack)) {
            try {
                parts = Json.object(Json.read(new String(Files.readAllBytes(pack), UTF8)));
                part(parts, "net.minecraft", minecraft, "Minecraft", null);
                part(parts, UID, version, "Antimatter", requires);
            } catch (RuntimeException damaged) {
                parts = null;
            }
        }
        if (parts == null) {
            parts = map("components", new ArrayList<Object>(), "formatVersion", new Json.Number("1"));
            part(parts, "net.minecraft", minecraft, "Minecraft", null);
            part(parts, UID, version, "Antimatter", requires);
        }
        write(pack, Json.write(parts));

        Path cfg = root.resolve("instance.cfg");
        if (!Files.exists(cfg)) {
            if (icon != null) try {
                Files.createDirectories(place.icons);
                Files.write(place.icons.resolve("antimatter.png"), icon);
                Files.write(root.resolve("antimatter.png"), icon); // goes along when the player exports it
            } catch (IOException withoutIcon) {
                // the launcher shows its usual one
            }
            StringBuilder args = new StringBuilder();
            for (Object f : flags(json, "default-user-jvm")) args.append(args.length() == 0 ? "" : " ").append(f);
            // The plain form without a header, which all of these launchers read; the newer ones rewrite it in their own.
            write(cfg, "InstanceType=OneSix\nname=Antimatter " + minecraft + "\niconKey=antimatter\n" + (args.length() == 0 ? "" : "OverrideJavaArgs=true\nJvmArgs=" + args + "\n")
                    + "notes=Antimatter works here without a mod loader. For other mods use Antimatter for Fabric or NeoForge in an instance with that mod loader.\n");
        }
        try (DirectoryStream<Path> old = Files.newDirectoryStream(libraries, "antimatter-game-*.jar")) {
            for (Path p : old) if (!p.getFileName().toString().equals(jar)) p.toFile().delete(); // stays while a game uses it, the next update takes it
        }
        return root;
    }

    /** Sets the version of one part and leaves everything else in the list as it is. */
    private static void part(Map<String, Object> parts, String uid, String version, String name, Map<String, Object> requires) {
        List<Object> all = Json.list(parts.get("components"));
        for (Object o : all) {
            Map<String, Object> c = Json.object(o);
            if (!uid.equals(c.get("uid"))) continue;
            c.put("version", version);
            c.put("cachedVersion", version);
            return;
        }
        Map<String, Object> c = map("cachedName", name, "cachedVersion", version, "uid", uid, "version", version);
        if (requires == null) c.put("important", Boolean.TRUE);
        else c.put("cachedRequires", list(requires));
        all.add(requires == null ? 0 : all.size(), c);
    }

    /**
     * The JVM flags Mojang's launcher would use on this computer, without those a launcher fills in or decides itself:
     * folders, class path, amount of memory, the thread rule of macOS and the name trick for old Intel drivers.
     */
    static List<Object> flags(Map<String, Object> json, String group) {
        List<Object> out = new ArrayList<Object>(), all = new ArrayList<Object>();
        Object arguments = json.get("arguments"), entries = arguments == null ? null : Json.object(arguments).get(group);
        if (entries == null) return out;
        for (Object e : Json.list(entries)) {
            if (e instanceof String) {
                all.add(e);
                continue;
            }
            Map<String, Object> m = Json.object(e);
            if (!fits(m.get("rules"))) continue;
            if (m.get("value") instanceof String) all.add(m.get("value"));
            else all.addAll(Json.list(m.get("value")));
        }
        for (int i = 0; i < all.size(); i++) {
            String f = (String) all.get(i);
            if (f.equals("-cp") || f.contains("${") || f.equals("-XstartOnFirstThread") || f.startsWith("-Xss") || f.startsWith("-Xm")
                    || f.startsWith("-XX:HeapDumpPath=") || f.startsWith("-XX:ErgoHeapSizeLimit=") || f.startsWith("-XX:MaxRAMPercentage=")) continue;
            // "--add-exports x" as one piece: these launchers split nothing, but a player who edits the list might.
            if (f.startsWith("--") && f.indexOf('=') < 0 && i + 1 < all.size()) f += "=" + all.get(++i);
            out.add(f);
        }
        return out;
    }

    private static boolean fits(Object rules) {
        if (rules == null) return true;
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT), me = os.contains("win") ? "windows" : os.contains("mac") ? "osx" : "linux";
        boolean ok = false;
        for (Object r : Json.list(rules)) {
            Map<String, Object> m = Json.object(r);
            boolean hit = m.get("features") == null;
            if (m.get("os") != null) {
                Map<String, Object> on = Json.object(m.get("os"));
                if (on.get("name") != null) hit &= me.equals(on.get("name"));
                if ("x86".equals(on.get("arch"))) hit &= System.getProperty("os.arch").equals("x86");
                if (on.get("versionRange") != null) {
                    Map<String, Object> range = Json.object(on.get("versionRange"));
                    String now = System.getProperty("os.version");
                    if (range.get("min") != null) hit &= compare(now, (String) range.get("min")) >= 0;
                    if (range.get("max") != null) hit &= compare(now, (String) range.get("max")) < 0;
                }
            }
            if (hit) ok = "allow".equals(m.get("action"));
        }
        return ok;
    }

    /** Java on Windows only says 10.0: that counts as new enough, builds from before April 2018 are long gone. */
    private static int compare(String a, String b) {
        String[] x = a.split("[^0-9]+"), y = b.split("[^0-9]+");
        for (int i = 0; i < Math.min(x.length, y.length); i++) {
            int d = Integer.compare(x[i].isEmpty() ? 0 : Integer.parseInt(x[i]), y[i].isEmpty() ? 0 : Integer.parseInt(y[i]));
            if (d != 0) return d;
        }
        return 0;
    }

    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], pairs[i + 1]);
        return m;
    }

    private static List<Object> list(Object one) {
        List<Object> l = new ArrayList<Object>();
        l.add(one);
        return l;
    }

    private static String hash(Path f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-1");
        try (InputStream in = Files.newInputStream(f)) {
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) d.update(b, 0, n);
        }
        byte[] sum = d.digest();
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 4; i++) s.append(String.format("%02x", sum[i]));
        return s.toString();
    }

    private static void write(Path f, String s) throws IOException {
        Path part = f.resolveSibling(f.getFileName() + ".part");
        Files.write(part, s.getBytes(UTF8));
        Files.move(part, f, StandardCopyOption.REPLACE_EXISTING);
    }
}
