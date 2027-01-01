package ee.vance.antimatter.plain.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.plain.BlockEntityBoxes;
import java.util.Iterator;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;

@Mixin(LevelRenderer.class)
abstract class BlockEntityViewMixin {
    @Shadow @Final private BlockEntityRenderDispatcher blockEntityRenderDispatcher;

    // The game already skips empty lists. Filter the remaining entries before pushPose.
    @ModifyExpressionValue(method = "renderLevel", require = 0,
            slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$CompiledSection;getRenderableBlockEntities()Ljava/util/List;")),
            at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;", ordinal = 0))
    private Iterator<BlockEntity> antimatter$visible(Iterator<BlockEntity> blocks, @Local Frustum frustum) {
        if (!Feature.ENTITY_CULL.on()) return blocks;
        return BlockEntityBoxes.visible((LevelRenderer) (Object) this, blockEntityRenderDispatcher, frustum, blocks);
    }

    // The global set has its own loop. Keep its draw-time check.
    @WrapWithCondition(method = "renderLevel", require = 0, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private boolean antimatter$global(BlockEntityRenderDispatcher dispatcher, BlockEntity be, float t, PoseStack pose, MultiBufferSource buffers, @Local Frustum frustum) {
        return !Feature.ENTITY_CULL.on() || BlockEntityBoxes.visible((LevelRenderer) (Object) this, dispatcher, frustum, be);
    }
}
