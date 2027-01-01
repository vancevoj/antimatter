package ee.vance.antimatter.plain.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.cull.EntityCull;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Plain Minecraft draws every block entity of a visible section, also behind the camera. NeoForge tests each one's box. */
@Mixin(LevelRenderer.class)
abstract class BlockEntityViewMixin {
    @WrapWithCondition(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private boolean antimatter$inView(BlockEntityRenderDispatcher dispatcher, BlockEntity be, float t, PoseStack pose, MultiBufferSource buffers, @Local Frustum frustum) {
        if (!Feature.ENTITY_CULL.on()) return true;
        var renderer = dispatcher.getRenderer(be);
        if (renderer == null) return true;
        var box = renderer.antimatter$getRenderBoundingBox(be);
        return (box.antimatter$isInfinite() || frustum.isVisible(box)) && !EntityCull.blockEntityHidden((LevelRenderer) (Object) this, dispatcher, be);
    }
}
