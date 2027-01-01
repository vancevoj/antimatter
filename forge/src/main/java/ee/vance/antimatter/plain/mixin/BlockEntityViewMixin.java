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
import ee.vance.antimatter.cull.EntityCull;

@Mixin(LevelRenderer.class)
abstract class BlockEntityViewMixin {
    @Shadow @Final private BlockEntityRenderDispatcher blockEntityRenderDispatcher;

    // Forge already checks the bounding box before setting up block rendering.
    // Reuse that answer and keep the visible section and global loops in their original order.
    @ModifyExpressionValue(method = "renderLevel", require = 0,
            slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$CompiledSection;getRenderableBlockEntities()Ljava/util/List;"),
                    to = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;checkPoseStack(Lcom/mojang/blaze3d/vertex/PoseStack;)V", ordinal = 1)),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/culling/Frustum;isVisible(Lnet/minecraft/world/phys/AABB;)Z"))
    private boolean antimatter$visible(boolean visible, @Local BlockEntity be) {
        return visible && (!Feature.ENTITY_CULL.on()
                || !EntityCull.blockEntityHidden((LevelRenderer) (Object) this, blockEntityRenderDispatcher, be));
    }
}
