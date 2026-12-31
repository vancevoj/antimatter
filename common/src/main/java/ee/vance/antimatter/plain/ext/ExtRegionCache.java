package ee.vance.antimatter.plain.ext;

/** Small additions to this version's class, so the shared source finds what later versions have. */
public interface ExtRegionCache {
    private net.minecraft.client.renderer.chunk.RenderRegionCache self() { return (net.minecraft.client.renderer.chunk.RenderRegionCache) this; }
    /** Null when there is nothing to draw in it or around it. */
    default net.minecraft.client.renderer.chunk.RenderChunkRegion createRegion(net.minecraft.world.level.Level level, net.minecraft.core.SectionPos pos) {
        var o = pos.origin();
        return self().createRegion(level, o.offset(-1, -1, -1), o.offset(16, 16, 16), 1);
    }
    default net.minecraft.client.renderer.chunk.RenderChunkRegion createRegion(net.minecraft.world.level.Level level, net.minecraft.core.SectionPos pos, boolean nullForEmpty) { return createRegion(level, pos); }
}
