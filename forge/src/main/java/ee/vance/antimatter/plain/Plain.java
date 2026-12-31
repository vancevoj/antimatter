package ee.vance.antimatter.plain;

import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.LoadingModList;
import net.neoforged.api.distmarker.Dist;

import java.nio.file.Path;
import java.util.List;

/** The facts about the game that Forge knows. */
public final class Plain {
    public static final String MINECRAFT = FMLLoader.versionInfo().mcVersion();
    public static final Dist DIST = FMLLoader.getDist().isClient() ? Dist.CLIENT : Dist.DEDICATED_SERVER;

    public record Mod(String id, String name, String version, Path path) {
    }

    private Plain() {
    }

    public static Path gameDir() {
        return FMLLoader.getGamePath().toAbsolutePath().normalize();
    }

    public static List<Mod> mods() {
        return LoadingModList.get().getMods().stream().map(m -> new Mod(m.getModId(), m.getDisplayName(), m.getVersion().toString(), m.getOwningFile().getFile().getFilePath())).toList();
    }
}
