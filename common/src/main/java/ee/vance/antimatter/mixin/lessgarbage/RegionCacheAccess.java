package ee.vance.antimatter.mixin.lessgarbage;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RenderRegionCache.class)
public interface RegionCacheAccess {
    @Accessor("chunkInfoCache")
    Long2ObjectMap<?> antimatter$chunks();
}
