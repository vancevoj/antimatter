package ee.vance.antimatter.join;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.platform.Mods;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.client.multiplayer.ClientRegistryLayer;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryDataLoader;

/**
 * Biomes, enchantments, variants and so on when a world on this machine is entered. The game's server writes them and
 * all tags into packets, the client reads every one of them from its data files again on the render thread, and then it
 * throws all of that away and takes the server's own objects. Here the server sends nothing and the client takes the
 * server's objects at once. Mod loaders have listeners along that way, so only the edition without one does it.
 */
public final class OwnRegistries {
    private static final boolean ALONE = Set.of("antimatter", "antimatter_shaders").containsAll(Mods.ids());

    private OwnRegistries() {
    }

    /** Server thread: whether the player of this machine needs no registries sent. */
    public static boolean shared() {
        return ALONE && Feature.JOIN_QUICK.on();
    }

    /** What the game keeps in the end: the server's registries that a client knows. */
    public static RegistryAccess.Frozen of(RegistryAccess.Frozen server) {
        var known = Stream.concat(ClientRegistryLayer.createRegistryAccess().compositeAccess().listRegistryKeys(), RegistryDataLoader.SYNCHRONIZED_REGISTRIES.stream().map(RegistryDataLoader.RegistryData::key));
        return new RegistryAccess.ImmutableRegistryAccess(known.distinct().map(server::lookupOrThrow).toList()).freeze();
    }
}
