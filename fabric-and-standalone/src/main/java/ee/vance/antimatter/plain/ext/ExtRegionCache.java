package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtRegionCache {
    default net.minecraft.client.renderer.chunk.RenderChunkRegion createRegion(net.minecraft.world.level.Level level, net.minecraft.core.SectionPos pos, boolean nullForEmpty) { return ((net.minecraft.client.renderer.chunk.RenderRegionCache) this).createRegion(level, pos); }
}
