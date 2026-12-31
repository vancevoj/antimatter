package ee.vance.antimatter.plain;

import net.fabricmc.loader.api.FabricLoader;
import net.neoforged.api.distmarker.Dist;

import java.nio.file.Path;
import java.util.List;

/** The facts about the game that Fabric knows. */
public final class Plain {
    public static final String MINECRAFT = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
    public static final Dist DIST = Dist.CLIENT;

    public record Mod(String id, String name, String version, Path path) {
    }

    private Plain() {
    }

    public static Path gameDir() {
        return FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
    }

    public static String version() {
        return FabricLoader.getInstance().getModContainer("antimatter").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("dev");
    }

    public static List<Mod> mods() {
        return FabricLoader.getInstance().getAllMods().stream().map(m -> new Mod(m.getMetadata().getId(), m.getMetadata().getName(), m.getMetadata().getVersion().getFriendlyString(),
                m.getOrigin().getKind() == net.fabricmc.loader.api.metadata.ModOrigin.Kind.PATH ? m.getOrigin().getPaths().get(0) : null)).toList();
    }
}
