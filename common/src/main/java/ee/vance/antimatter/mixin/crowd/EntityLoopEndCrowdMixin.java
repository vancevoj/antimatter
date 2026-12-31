package ee.vance.antimatter.mixin.crowd;

import ee.vance.antimatter.crowd.Crowd;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applied after the other patches at the end of the entity loop: they may still hand in entities. */
@Mixin(value = LevelRenderer.class, priority = 1200)
abstract class EntityLoopEndCrowdMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void antimatter$crowdFrame(CallbackInfo ci) {
        Crowd.frame();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/renderer/LevelRenderer;checkPoseStack(Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void antimatter$crowdBlocks(CallbackInfo ci) {
        Crowd.finishBlocks();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endLastBatch()V"))
    private void antimatter$crowdDraw(CallbackInfo ci) {
        Crowd.finish();
    }
}
