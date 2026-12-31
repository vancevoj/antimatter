package ee.vance.antimatter.platform;

import net.fabricmc.loader.api.FabricLoader;

import java.util.Set;
import java.util.stream.Collectors;

/** Which mods are installed, known before any game class loads. This one: Fabric. */
public final class Mods {
    private Mods() {
    }

    public static Set<String> ids() {
        return FabricLoader.getInstance().getAllMods().stream().map(m -> m.getMetadata().getId()).collect(Collectors.toUnmodifiableSet());
    }
}
