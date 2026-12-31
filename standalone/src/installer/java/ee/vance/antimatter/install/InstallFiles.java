package ee.vance.antimatter.install;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;

/** The client ports share one set of launcher checks. Never take over a player's existing profile. */
final class InstallFiles {
    private static final String MAIN = "ee.vance.antimatter.plain.PlainMain";
    private static final String PATCH = "ee.vance.antimatter";
    private InstallFiles() {}

    private static Map<String, Object> object(Path file) throws IOException, Setup.Problem {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw unreadable(file);
        String text = new String(Files.readAllBytes(file), Setup.UTF8);
        try {
            Object value = Json.read(text);
            if (value instanceof Map) return Json.object(value);
        } catch (RuntimeException malformed) {
            // The launcher may still be writing it.
        }
        throw unreadable(file);
    }

    private static Setup.Problem unreadable(Path file) {
        return new Setup.Problem("This file could not be read. It was left unchanged.\n" + file);
    }

    /** Check both profile lists before either file or the installed game is changed. */
    static void profiles(Path home, String id) throws IOException, Setup.Problem {
        Path folder = home.resolve("versions").resolve(id), info = folder.resolve(id + ".json");
        if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) throw unreadable(folder);
            if (Files.exists(info) || Files.exists(folder.resolve(id + ".jar"))) {
                Map<String, Object> entry = object(info);
                if (!id.equals(entry.get("id")) || !MAIN.equals(entry.get("mainClass")))
                    throw new Setup.Problem("Another version uses this folder. It was left unchanged.\n" + folder);
            }
        }
        for (String name : new String[]{"launcher_profiles.json", "launcher_profiles_microsoft_store.json"}) {
            Path file = home.resolve(name);
            if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                Object list = object(file).get("profiles");
                if (list != null && !(list instanceof Map)) throw unreadable(file);
            }
        }
    }

    private static boolean ours(Object value, String id) {
        return value instanceof Map && id.equals(Json.object(value).get("lastVersionId"));
    }

    static String key(Map<String, Object> profiles, String minecraft, String id) {
        String base = "antimatter-" + minecraft;
        // A player may have removed an earlier collision between installations.
        for (String name : profiles.keySet()) {
            if ((name.equals(base) || name.startsWith(base + "-") && name.substring(base.length() + 1).matches("[0-9]+"))
                    && ours(profiles.get(name), id)) return name;
        }
        String key = base;
        for (int i = 2; profiles.containsKey(key); i++) key = base + "-" + i;
        return key;
    }

    static boolean remove(Map<String, Object> list, String minecraft, String id) {
        if (list == null) return false;
        String name = key(list, minecraft, id);
        return ours(list.get(name), id) && list.remove(name) != null;
    }

    /** A half-finished install may contain our working files. Other instance folders belong to the player. */
    static boolean available(Path root, String minecraft) {
        return !Files.exists(root, LinkOption.NOFOLLOW_LINKS) ||
                Files.isDirectory(root.resolve("antimatter").resolve(minecraft))
                && !Files.exists(root.resolve("instance.cfg")) && !Files.exists(root.resolve("mmc-pack.json"))
                && !Files.exists(root.resolve("patches").resolve(PATCH + ".json"));
    }

    static Map<String, Object> components(Path root, String minecraft, boolean backup) throws IOException, Setup.Problem {
        Path patch = root.resolve("patches").resolve(PATCH + ".json");
        if (Files.exists(patch)) {
            Map<String, Object> old = object(patch);
            if (!PATCH.equals(old.get("uid")) || !MAIN.equals(old.get("mainClass"))) throw unreadable(patch);
        }
        Path pack = root.resolve("mmc-pack.json");
        if (!Files.exists(pack, LinkOption.NOFOLLOW_LINKS)) return null;
        Map<String, Object> parts = object(pack);
        try {
            for (Object part : Json.list(parts.get("components"))) {
                Map<String, Object> c = Json.object(part);
                if ("net.minecraft".equals(c.get("uid")) && !minecraft.equals(c.get("version")))
                    throw new Setup.Problem("This instance uses another Minecraft version. It was left unchanged.");
            }
        } catch (RuntimeException malformed) {
            throw unreadable(pack);
        }
        if (backup) Files.copy(pack, pack.resolveSibling("mmc-pack.json.before-antimatter"), StandardCopyOption.REPLACE_EXISTING);
        return parts;
    }

    static String previous(Path patch, String minecraft) throws IOException, Setup.Problem {
        if (!Files.isRegularFile(patch)) return null;
        Object main = object(patch).get("mainJar");
        if (!(main instanceof Map) || !"local".equals(Json.object(main).get("MMC-hint"))) return null;
        Object name = Json.object(main).get("MMC-filename");
        String prefix = "antimatter-game-" + minecraft + "-";
        if (!(name instanceof String) || !((String) name).startsWith(prefix)) return null;
        return ((String) name).substring(prefix.length()).matches("[0-9a-f]{8}[.]jar") ? (String) name : null;
    }
}
