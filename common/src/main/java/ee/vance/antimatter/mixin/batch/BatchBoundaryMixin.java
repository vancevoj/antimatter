package ee.vance.antimatter.mixin.batch;

import ee.vance.antimatter.batch.Batcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One entity's render is one boundary: its draws keep their order among themselves. */
@Mixin(EntityRenderDispatcher.class)
public abstract class BatchBoundaryMixin {
    @Inject(require = 0, method = "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"))
    private void antimatter$begin(CallbackInfo ci) {
        Batcher.boundaryBegin();
    }

    @Inject(require = 0, method = "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("RETURN"))
    private void antimatter$end(CallbackInfo ci) {
        Batcher.boundaryEnd();
    }
}
