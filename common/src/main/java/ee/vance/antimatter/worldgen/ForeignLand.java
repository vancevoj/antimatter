package ee.vance.antimatter.worldgen;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.List;
import java.util.Set;

/**
 * Whether another mod brings code of its own for new land: kinds of features, of structures and of what they are made of. The game places
 * them one after the other, and such code may count on that (a list it fills and reads again, blocks far outside of its chunk). Data packs
 * only put the game's own kinds together.
 */
final class ForeignLand {
    private static final Set<String> KNOWN = Set.of("minecraft", "neoforge");

    private ForeignLand() {
    }

    /** The first kind that is not the game's, null when there is none. After the registries are filled. */
    static String first() {
        for (Registry<?> r : List.of(BuiltInRegistries.FEATURE_TYPE, BuiltInRegistries.PLACEMENT_MODIFIER_TYPE, BuiltInRegistries.BLOCK_STATE_PROVIDER_TYPE,
                BuiltInRegistries.FOLIAGE_PLACER_TYPE, BuiltInRegistries.TRUNK_PLACER_TYPE, BuiltInRegistries.ROOT_PLACER_TYPE, BuiltInRegistries.TREE_DECORATOR_TYPE,
                BuiltInRegistries.STRUCTURE_TYPE, BuiltInRegistries.STRUCTURE_PIECE, BuiltInRegistries.STRUCTURE_PROCESSOR, BuiltInRegistries.STRUCTURE_POOL_ELEMENT,
                BuiltInRegistries.CHUNK_GENERATOR)) {
            for (var id : r.keySet()) {
                if (!KNOWN.contains(id.getNamespace())) return id.toString();
            }
        }
        return null;
    }
}
