package ee.vance.antimatter.mixin.renderscale;

import ee.vance.antimatter.scale.RenderScale;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** render.scale: the world renders into the scaled target from the start of renderLevel until the hand. */
@Mixin(GameRenderer.class)
abstract class GameRendererRenderScaleMixin {
    @Shadow private float zoom;
    @Shadow private boolean renderHand;

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void antimatter$scaleBegin(float partialTick, long nanos, com.mojang.blaze3d.vertex.PoseStack viewPose, CallbackInfo ci) {
        RenderScale.beginLevel(this.zoom != 1.0F);
    }

    /** The world is finished (AFTER_LEVEL dispatched), the hand comes next: copy it up to the window's size. */
    @Inject(method = "renderLevel", at = @At(value = "INVOKE_STRING",
            target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=hand"))
    private void antimatter$scaleFinish(float partialTick, long nanos, com.mojang.blaze3d.vertex.PoseStack viewPose, CallbackInfo ci) {
        // With renderHand the next GL call is the hand's own depth clear (RenderSystem.clear(256)) on the main target.
        RenderScale.finishLevel(this.renderHand);
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void antimatter$scaleEnd(float partialTick, long nanos, com.mojang.blaze3d.vertex.PoseStack viewPose, CallbackInfo ci) {
        RenderScale.finishLevel();
    }
}
