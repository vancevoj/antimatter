package ee.vance.antimatter.mixin.batch;

import ee.vance.antimatter.batch.Batcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One block entity's render is one boundary: its draws keep their order among themselves. */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BatchBlockEntityBoundaryMixin {
    @Inject(require = 0, method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"))
    private void antimatter$begin(CallbackInfo ci) {
        Batcher.boundaryBegin();
    }

    @Inject(require = 0, method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("RETURN"))
    private void antimatter$end(CallbackInfo ci) {
        Batcher.boundaryEnd();
    }
}
