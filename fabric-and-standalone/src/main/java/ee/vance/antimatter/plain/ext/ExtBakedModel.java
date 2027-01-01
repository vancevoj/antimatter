package ee.vance.antimatter.plain.ext;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.common.util.TriState;

import java.util.List;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtBakedModel {
    private BakedModel self() { return (BakedModel) this; }
    default List<BakedQuad> getQuads(BlockState state, Direction side, RandomSource random, ModelData data, RenderType type) { return self().getQuads(state, side, random); }
    default TriState useAmbientOcclusion(BlockState state, ModelData data, RenderType type) { return self().useAmbientOcclusion() ? TriState.DEFAULT : TriState.FALSE; }
    default ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) { return ChunkRenderTypeSet.of(ItemBlockRenderTypes.getChunkRenderType(state)); }
    default List<RenderType> getRenderTypes(ItemStack stack, boolean fabulous) { return List.of(ItemBlockRenderTypes.getRenderType(stack, fabulous)); }
    default List<BakedModel> antimatter$getRenderPasses(ItemStack stack, boolean fabulous) { return List.of(self()); }
    default BakedModel antimatter$applyTransform(ItemDisplayContext context, PoseStack pose, boolean left) { self().getTransforms().getTransform(context).apply(left, pose); return self(); }
    default TextureAtlasSprite getParticleIcon(ModelData data) { return self().getParticleIcon(); }
    default ModelData getModelData(net.minecraft.world.level.BlockAndTintGetter level, net.minecraft.core.BlockPos pos, BlockState state, ModelData data) { return data; }
}
