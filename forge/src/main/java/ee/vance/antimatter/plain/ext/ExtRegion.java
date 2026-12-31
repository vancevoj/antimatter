package ee.vance.antimatter.plain.ext;

import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraftforge.client.model.data.ModelData;

import java.util.Map;

public interface ExtRegion {
    /** What mods stored for the models of this section when its rebuild was asked for (plain/mixin/RebuildMesherMixin puts it here). */
    @SuppressWarnings("unchecked")
    default ModelData getModelData(BlockPos pos) {
        var kept = (Map<BlockPos, ModelData>) ((RenderChunkRegion) this).antimatter$models;
        return kept == null ? ModelData.EMPTY : kept.getOrDefault(pos, ModelData.EMPTY);
    }
}
