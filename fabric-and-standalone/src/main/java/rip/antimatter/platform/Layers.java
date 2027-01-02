package rip.antimatter.platform;

import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.world.level.block.state.BlockState;

/** Which layer a part of a block's model is drawn in. */
public final class Layers {
    private Layers() {
    }

    public static ChunkSectionLayer of(BlockModelPart part, BlockState state) {
        return ItemBlockRenderTypes.getChunkRenderType(state);
    }
}
