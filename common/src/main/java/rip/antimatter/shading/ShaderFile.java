package rip.antimatter.shading;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Explain why a file in mods cannot supply the shader controls. Never load it as code. */
public final class ShaderFile {
    private ShaderFile() {}

    /** A missing file and an unreadable file cannot establish a mismatch. */
    public static String wrong(Path mods, String version, boolean forge) {
        return scan(mods, version, forge, false);
    }

    public static boolean present(Path mods, String version, boolean forge) {
        if (ShaderFile.class.getResource("/antimatter-addons/antimatter_shaders.properties") != null
                && ShaderFile.class.getResource("/rip/antimatter/shaders/LegacyRenderer.class") != null) return true;
        return forge && scan(mods, version, true, true) != null;
    }

    private static String scan(Path mods, String version, boolean forge, boolean present) {
        String wrong = null;
        for (Path dir : new Path[]{mods, mods.resolve(version)}) {
            try (DirectoryStream<Path> paths = Files.newDirectoryStream(dir, "antimatter-shaders-*.jar")) {
                for (Path path : paths) {
                    String name = path.getFileName().toString();
                    if (!name.matches("antimatter-shaders-(fabric-|neoforge-|forge-)?[0-9].*") || !Files.isRegularFile(path)) continue;
                    try (ZipFile jar = new ZipFile(path.toFile())) {
                        ZipEntry entry = jar.getEntry("antimatter-addons/antimatter_shaders.properties");
                        if (entry != null && entry.getSize() >= 0 && entry.getSize() <= 65536) {
                            Properties about = new Properties();
                            try (InputStream in = jar.getInputStream(entry)) { about.load(in); }
                            if (!"antimatter_shaders".equals(about.getProperty("id"))) continue;
                            boolean legacy = jar.getEntry("mcmod.info") != null;
                            if (legacy == forge && version.equals(about.getProperty("minecraft"))) return present ? name : null;
                            wrong = name;
                        } else if (jar.getEntry("fabric.mod.json") != null || jar.getEntry("META-INF/mods.toml") != null
                                || jar.getEntry("META-INF/neoforge.mods.toml") != null) {
                            wrong = name;
                        }
                    } catch (IOException | IllegalArgumentException ignored) {
                        // Damaged archives are left for the loader to diagnose.
                    }
                }
            } catch (IOException | DirectoryIteratorException | SecurityException ignored) {
                // Both mods directories are optional.
            }
        }
        return present ? null : wrong;
    }
}
