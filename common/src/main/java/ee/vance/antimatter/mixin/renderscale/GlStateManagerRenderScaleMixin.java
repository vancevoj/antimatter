package ee.vance.antimatter.mixin.renderscale;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.scale.RenderScale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** render.scale safety nets: a window sized viewport on the scaled target, or a bind of a cached main target. */
@Mixin(GlStateManager.class)
abstract class GlStateManagerRenderScaleMixin {
    @Inject(method = "_viewport", at = @At("HEAD"))
    private static void antimatter$scaleViewportCheck(int x, int y, int width, int height, CallbackInfo ci) {
        if (RenderScale.swapped) {
            RenderScale.onViewport(width, height);
        }
    }

    @Inject(method = "_glBindFramebuffer", at = @At("HEAD"))
    private static void antimatter$scaleBindCheck(int target, int framebuffer, CallbackInfo ci) {
        if (RenderScale.swapped) {
            RenderScale.onBind(target, framebuffer);
        }
    }
}
