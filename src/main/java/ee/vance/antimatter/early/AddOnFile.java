package ee.vance.antimatter.early;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/**
 * Antimatter Shaders has a file for every mod loader and one for playing without. A loader passes over a file that is not its own, without a message in the game. The menus of the
 * first seconds went by the name alone: a button for shader packs was there and disappeared.
 */
public final class AddOnFile {
    /** What each loader reads in a file that is made for it, and its name. A file with none of them is for playing without a loader. */
    private static final String[][] LOADERS = {
            {"net/fabricmc/loader/api/FabricLoader.class", "fabric.mod.json", "Fabric"},
            {"net/neoforged/fml/loading/FMLLoader.class", "META-INF/neoforge.mods.toml", "NeoForge"},
            {"net/minecraftforge/fml/loading/FMLLoader.class", "META-INF/mods.toml", "Forge"}};

    private AddOnFile() {
    }

    /** The place in {@link #LOADERS}, or -1: no mod loader. */
    static int here() {
        for (int i = 0; i < LOADERS.length; i++) if (AddOnFile.class.getClassLoader().getResource(LOADERS[i][0]) != null) return i;
        return -1;
    }

    /** Whether the loader takes this file. One that cannot be read is not judged. */
    static boolean fits(Path jar, int loader) {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            if (loader >= 0) return z.getEntry(LOADERS[loader][1]) != null;
            for (String[] l : LOADERS) if (z.getEntry(l[1]) != null) return false;
            return true;
        } catch (IOException unreadable) {
            return true;
        }
    }

    public static boolean fits(Path jar) {
        return fits(jar, here());
    }

    /** The add-on's file in this mods folder when it cannot run here, or null: there is none, or one that can. */
    static String wrong(Path mods, int loader) {
        String wrong = null;
        try (var files = Files.newDirectoryStream(mods, "antimatter-shaders*.jar")) {
            for (Path file : files) {
                if (!file.getFileName().toString().matches("antimatter-shaders-(fabric-|neoforge-|forge-)?\\d.*")) continue;
                if (fits(file, loader)) return null;
                wrong = file.getFileName().toString();
            }
        } catch (IOException | DirectoryIteratorException none) {
            return null;
        }
        return wrong;
    }

    public static String wrong(Path mods) {
        return wrong(mods, here());
    }

    /** "Fabric", "NeoForge", "Forge", or null without a mod loader. */
    public static String loader() {
        int i = here();
        return i < 0 ? null : LOADERS[i][2];
    }
}
