package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtOutline {
    default boolean hasCustomOutlineRendering(net.minecraft.world.entity.player.Player player) { return false; }
}
