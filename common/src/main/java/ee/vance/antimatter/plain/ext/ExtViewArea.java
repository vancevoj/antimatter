package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtViewArea {
    default net.minecraft.world.level.LevelHeightAccessor getLevelHeightAccessor() { return ((net.minecraft.client.renderer.ViewArea) this).level; }
}
