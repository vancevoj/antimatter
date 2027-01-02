package rip.antimatter.terrain;

import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.util.TriState;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;

import java.util.List;

/** What is drawn of one leaf block: the sides without another leaf behind them. */
record LeafSides(BlockModelPart of, List<BakedQuad> down, List<BakedQuad> up, List<BakedQuad> north, List<BakedQuad> south, List<BakedQuad> west, List<BakedQuad> east) implements BlockModelPart {
    @Override
    public List<BakedQuad> getQuads(Direction side) {
        if (side == null) return List.of();
        return switch (side) {
            case DOWN -> down;
            case UP -> up;
            case NORTH -> north;
            case SOUTH -> south;
            case WEST -> west;
            case EAST -> east;
        };
    }

    @Override
    public boolean useAmbientOcclusion() {
        return of.useAmbientOcclusion();
    }

    @Override
    public TextureAtlasSprite particleIcon() {
        return of.particleIcon();
    }

    @Override
    public ChunkSectionLayer getRenderType(BlockState state) {
        return of.getRenderType(state);
    }

    @Override
    public TriState ambientOcclusion() {
        return of.ambientOcclusion();
    }
}
