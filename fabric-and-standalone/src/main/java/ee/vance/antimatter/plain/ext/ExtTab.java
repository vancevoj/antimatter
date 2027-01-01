package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtTab {
    default boolean antimatter$hasSearchBar() { return ((net.minecraft.world.item.CreativeModeTab) this).getType() == net.minecraft.world.item.CreativeModeTab.Type.SEARCH; }
}
