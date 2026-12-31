package ee.vance.antimatter.mixin.animtex;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.animtex.AnimTex;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Block models drawn by entities and block entities (falling blocks, pistons, minecart and enderman blocks, block
 * entity renderers that draw block models) into the frame's own buffers are drawn in this frame: a sprite read there is
 * a use for this frame, as for items. Section compiles never count here (their own collector comes first); any other
 * consumer stays a permanent use. One bracket per model, not per vertex.
 */
@Mixin(ModelBlockRenderer.class)
public abstract class ModelBlockRendererAnimMixin {
    @Inject(method = "renderModel(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/client/resources/model/BakedModel;FFFIILnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V",
            at = @At("HEAD"))
    private void antimatter$modelBegin(PoseStack.Pose pose, VertexConsumer consumer, BlockState state, BakedModel model, float r, float g, float b,
                                       int light, int overlay, ModelData data, RenderType type, CallbackInfo ci) {
        AnimTex.beginImmediate(consumer);
    }

    @Inject(method = "renderModel(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/client/resources/model/BakedModel;FFFIILnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V",
            at = @At("RETURN"))
    private void antimatter$modelEnd(PoseStack.Pose pose, VertexConsumer consumer, BlockState state, BakedModel model, float r, float g, float b,
                                     int light, int overlay, ModelData data, RenderType type, CallbackInfo ci) {
        AnimTex.endImmediate();
    }

    @Inject(method = "tesselateBlock(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/client/resources/model/BakedModel;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;JILnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V",
            at = @At("HEAD"))
    private void antimatter$blockBegin(BlockAndTintGetter level, BakedModel model, BlockState state, BlockPos pos, PoseStack poseStack, VertexConsumer consumer,
                                       boolean checkSides, RandomSource random, long seed, int overlay, ModelData data, RenderType type, CallbackInfo ci) {
        AnimTex.beginImmediate(consumer);
    }

    @Inject(method = "tesselateBlock(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/client/resources/model/BakedModel;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;JILnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V",
            at = @At("RETURN"))
    private void antimatter$blockEnd(BlockAndTintGetter level, BakedModel model, BlockState state, BlockPos pos, PoseStack poseStack, VertexConsumer consumer,
                                     boolean checkSides, RandomSource random, long seed, int overlay, ModelData data, RenderType type, CallbackInfo ci) {
        AnimTex.endImmediate();
    }
}
