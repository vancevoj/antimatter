package ee.vance.antimatter.terrain;

import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;

/** Duck interface on VertexBuffer: set for the five layer buffers of every render section. */
public interface TerrainBuffer {
    SectionRenderDispatcher.RenderSection antimatter$owner();

    int antimatter$layer();

    void antimatter$own(SectionRenderDispatcher.RenderSection owner, int layer);
}
