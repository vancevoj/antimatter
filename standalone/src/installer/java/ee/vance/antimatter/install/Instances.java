package ee.vance.antimatter.install;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

import static ee.vance.antimatter.install.Setup.UTF8;

/** The local game component shared by Prism Launcher, MultiMC and PolyMC. */
final class Instances {
    private static final String UID = "ee.vance.antimatter";
    private final Place place;
    private final String minecraft, version;
    final Path root, gameDir;
    private final Path pack;
    private final String before, after, previous;

    Instances(Place place, String minecraft, String version) throws IOException, Setup.Problem {
        this.place = place;
        this.minecraft = minecraft;
        this.version = version;
        root = folder();
        Path dotted = root.resolve(".minecraft"), plain = root.resolve("minecraft");
        gameDir = Files.isDirectory(dotted) && !Files.isDirectory(plain) ? dotted : plain;
        pack = root.resolve("mmc-pack.json");
        before = Files.exists(pack) ? text(pack) : null;
        previous = Files.exists(patch(root)) ? text(patch(root)) : null;
        try {
            Map<String, Object> parts = before == null ? map("components", new ArrayList<Object>(), "formatVersion", new Json.Number("1"))
                    : Json.object(Json.read(before));
            for (Object entry : Json.list(parts.get("components"))) {
                Map<String, Object> c = Json.object(entry);
                if ("net.minecraft".equals(c.get("uid")) && !minecraft.equals(c.get("version")))
                    throw new Setup.Problem("This instance now uses another Minecraft version. It was left unchanged.");
            }
            part(parts, "net.minecraft", minecraft, "Minecraft", null);
            part(parts, UID, version, "Antimatter", requires());
            after = Json.write(parts);
        } catch (RuntimeException damaged) {
            throw new Setup.Problem("The instance file could not be read. It was left unchanged.\n" + pack);
        }
    }

    private static Path patch(Path p) { return p.resolve("patches").resolve(UID + ".json"); }

    private static String text(Path p) throws IOException { return new String(Files.readAllBytes(p), UTF8); }

    /** An existing game might have a new display name or folder name. Only update our own instance. */
    private Path folder() throws IOException {
        if (Files.isDirectory(place.instances)) {
            try (DirectoryStream<Path> all = Files.newDirectoryStream(place.instances)) {
                for (Path p : all) {
                    if (!Files.isRegularFile(patch(p)) || !Files.isDirectory(p.resolve("antimatter").resolve(minecraft))) continue;
                    try {
                        Map<String, Object> data = Json.object(Json.read(text(patch(p))));
                        if (UID.equals(data.get("uid")) && requires().equals(Json.list(data.get("requires")).get(0))
                                && "ee.vance.antimatter.plain.PlainMain".equals(data.get("mainClass"))) return p;
                    } catch (RuntimeException unknown) {
                        // Leave a damaged instance alone.
                    }
                }
            }
        }
        String name = "Antimatter " + minecraft;
        for (int i = 1; ; i++) {
            Path p = place.instances.resolve(i == 1 ? name : name + " (" + i + ")");
            if (!Files.exists(p) || Files.isDirectory(p.resolve("antimatter").resolve(minecraft))
                    && !Files.exists(patch(p)) && !Files.exists(p.resolve("instance.cfg")) && !Files.exists(p.resolve("mmc-pack.json"))) return p;
        }
    }

    private Map<String, Object> requires() { return map("uid", "net.minecraft", "equals", minecraft); }

    private static boolean changed(Path file, String before) throws IOException {
        return before == null ? Files.exists(file) : !Files.isRegularFile(file) || !before.equals(text(file));
    }

    void install(Path game) throws Exception {
        if (changed(pack, before) || changed(patch(root), previous))
            throw new Setup.Problem("The instance changed. Close the launcher and try again.");
        if (before != null) Files.copy(pack, pack.resolveSibling("mmc-pack.json.before-antimatter"), StandardCopyOption.REPLACE_EXISTING);
        Path libraries = root.resolve("libraries");
        Files.createDirectories(libraries);
        Files.createDirectories(patch(root).getParent());
        Files.createDirectories(gameDir);
        String prefix = "antimatter-game-" + minecraft + "-";
        String jar = prefix + hash(game) + ".jar";
        Files.move(game, libraries.resolve(jar), StandardCopyOption.REPLACE_EXISTING);
        Map<String, Object> main = map("name", "ee.vance.antimatter:game:" + minecraft, "MMC-hint", "local",
                "MMC-filename", jar, "MMC-displayname", "Antimatter for Minecraft " + minecraft);
        Map<String, Object> data = map("formatVersion", new Json.Number("1"), "uid", UID, "name", "Antimatter",
                "version", version, "type", "release", "order", new Json.Number("10"), "requires", list(requires()),
                "mainClass", "ee.vance.antimatter.plain.PlainMain", "mainJar", main, "+jvmArgs", list("-Dantimatter.version=" + version));
        write(patch(root), Json.write(data));
        write(pack, after);
        if (previous != null) {
            // Remove only the old component's own unmodified local copy, after the new one is in place.
            try {
                Map<String, Object> old = Json.object(Json.object(Json.read(previous)).get("mainJar"));
                String name = (String) old.get("MMC-filename");
                if ("local".equals(old.get("MMC-hint")) && !jar.equals(name) && name != null && name.startsWith(prefix)
                        && name.substring(prefix.length()).matches("[0-9a-f]{8}[.]jar")) {
                    Path file = libraries.resolve(name);
                    if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && name.equals(prefix + hash(file) + ".jar"))
                        Files.delete(file);
                }
            } catch (Exception keep) {
                // The old file can still be in use.
            }
        }
        Path cfg = root.resolve("instance.cfg");
        if (!Files.exists(cfg)) {
            try (InputStream in = Setup.class.getResourceAsStream("/antimatter-icon-128.png")) {
                if (in != null) {
                    byte[] icon = Setup.bytes(in);
                    Files.createDirectories(place.icons);
                    if (!Files.exists(place.icons.resolve("antimatter.png"))) Files.write(place.icons.resolve("antimatter.png"), icon);
                    Files.write(root.resolve("antimatter.png"), icon);
                }
            } catch (IOException withoutIcon) {
                // A launcher can use its default icon.
            }
            write(cfg, "InstanceType=OneSix\nname=Antimatter " + minecraft + "\niconKey=antimatter\n"
                    + "notes=Antimatter works here without a mod loader. For other mods, use the Forge edition in a separate instance.\n");
        }
    }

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
