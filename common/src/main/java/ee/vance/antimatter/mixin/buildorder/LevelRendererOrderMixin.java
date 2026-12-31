package ee.vance.antimatter.mixin.buildorder;

import ee.vance.antimatter.chunks.BuildOrder;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Publishes the frame's camera and frustum before vanilla schedules this frame's section builds. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererOrderMixin {
    @Inject(method = "setupRender", at = @At("HEAD"))
    private void antimatter$view(Camera camera, Frustum frustum, boolean hasCapturedFrustum, boolean isSpectator, CallbackInfo ci) {
        var p = camera.getPosition();
        BuildOrder.frame(frustum, p.x, p.y, p.z);
    }
}
