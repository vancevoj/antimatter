package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtSearchTrees {
    default void updateCreativeTooltips(net.minecraft.core.HolderLookup.Provider registries, java.util.List<net.minecraft.world.item.ItemStack> items, net.minecraft.client.multiplayer.SessionSearchTrees.Key key) { ((net.minecraft.client.multiplayer.SessionSearchTrees) this).updateCreativeTooltips(registries, items); }
    default void updateCreativeTags(java.util.List<net.minecraft.world.item.ItemStack> items, net.minecraft.client.multiplayer.SessionSearchTrees.Key key) { ((net.minecraft.client.multiplayer.SessionSearchTrees) this).updateCreativeTags(items); }
}
