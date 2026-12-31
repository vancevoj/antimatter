package ee.vance.antimatter.boot.cache;

import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * Everything outside a class's own bytes that its transformation can depend on and that is known before the game
 * starts: every file under the mods folder (jars, nested caches such as Connector's), every entry of the launch class
 * path and module path, loader and game versions, the JVM, and the cache format.
 */
final class Fingerprint {
    private Fingerprint() {
    }

    static String compute() throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        put(md, "format 1");
        put(md, System.getProperty("java.vm.version"));
        try {
            var v = FMLLoader.versionInfo();
            put(md, v.mcVersion() + " " + v.neoForgeVersion() + " " + v.fmlVersion());
        } catch (Throwable t) {
            put(md, "versions?");
        }
        Path mods = FMLPaths.MODSDIR.get();
        if (Files.isDirectory(mods)) {
            try (Stream<Path> s = Files.walk(mods)) {
                List<Path> files = s.filter(Files::isRegularFile).sorted().toList();
                for (Path p : files) {
                    file(md, mods.relativize(p).toString(), p);
                }
            }
        }
        for (String prop : new String[] {"java.class.path", "jdk.module.path", "legacyClassPath"}) {
            String v = System.getProperty(prop);
            if (v == null) {
                continue;
            }
            for (String e : v.split(File.pathSeparator)) {
                if (!e.isBlank()) {
                    file(md, e, Path.of(e));
                }
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static void file(MessageDigest md, String label, Path p) {
        put(md, label);
        try {
            BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class);
            put(md, a.size() + " " + a.lastModifiedTime().toMillis());
        } catch (IOException e) {
            put(md, "missing");
        }
    }

    private static void put(MessageDigest md, String s) {
        md.update(s.getBytes(StandardCharsets.UTF_8));
        md.update((byte) 0);
    }
}
