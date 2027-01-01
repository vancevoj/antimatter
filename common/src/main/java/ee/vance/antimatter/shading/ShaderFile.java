package ee.vance.antimatter.shading;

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

    public static String notice(Path config, String version) {
        boolean forge = ShaderFile.class.getResource("/ee/vance/antimatter/forge/CorePlugin.class") != null;
        return notice(config.resolveSibling("mods"), version, forge);
    }

    static String notice(Path mods, String version, boolean forge) {
        boolean found = false;
        for (Path dir : new Path[]{mods, mods.resolve(version)}) {
            try (DirectoryStream<Path> paths = Files.newDirectoryStream(dir, "antimatter-shaders-*.jar")) {
                for (Path path : paths) {
                    if (!path.getFileName().toString().matches("antimatter-shaders-(fabric-|neoforge-|forge-)?\\d.*\\.jar")) continue;
                    if (!Files.isRegularFile(path)) continue;
                    try (ZipFile jar = new ZipFile(path.toFile())) {
                        ZipEntry entry = jar.getEntry("antimatter-addons/antimatter_shaders.properties");
                        if (entry != null && entry.getSize() >= 0 && entry.getSize() <= 65536) {
                            Properties about = new Properties();
                            try (InputStream in = jar.getInputStream(entry)) { about.load(in); }
                            if (!"antimatter_shaders".equals(about.getProperty("id"))) continue;
                            if (forge && jar.getEntry("mcmod.info") != null && version.equals(about.getProperty("minecraft")))
                                return null;
                            found = true;
                        } else if (jar.getEntry("fabric.mod.json") != null || jar.getEntry("META-INF/mods.toml") != null
                                || jar.getEntry("META-INF/neoforge.mods.toml") != null) {
                            found = true;
                        }
                    } catch (IOException | IllegalArgumentException ignored) {
                        // A damaged file tells us nothing about its edition.
                    }
                }
            } catch (IOException | DirectoryIteratorException | SecurityException ignored) {
                // The mods folders are optional.
            }
        }
        if (!found) return null;
        if (forge) return "Use Antimatter Shaders for Forge " + version + ".";
        return "Open Antimatter Shaders " + version + " standalone.";
    }
}
