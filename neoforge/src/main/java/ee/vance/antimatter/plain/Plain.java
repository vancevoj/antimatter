package ee.vance.antimatter.plain;

import ee.vance.antimatter.neo.Loader;
import net.neoforged.api.distmarker.Dist;

import java.nio.file.Path;
import java.util.List;

/** The facts about the game that NeoForge knows. */
public final class Plain {
    public static final String MINECRAFT = Loader.minecraft();
    public static final Dist DIST = Loader.client() ? Dist.CLIENT : Dist.DEDICATED_SERVER;

    public record Mod(String id, String name, String version, Path path) {
    }

    private Plain() {
    }

    public static Path gameDir() {
        return Loader.gameDir();
    }

    public static String version() {
        return Loader.version("antimatter");
    }

    public static List<Mod> mods() {
        var all = Loader.mods();
        return all == null ? List.of() : all.stream().map(m -> new Mod(m.id(), m.name(), m.version(), m.file())).toList();
    }
}
