package ee.vance.antimatter.mixin.renderscale;

import com.mojang.blaze3d.pipeline.RenderTarget;
import ee.vance.antimatter.scale.RenderScale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** render.scale: a bind without a viewport gets the viewport of the bound target's own size while the world is scaled. */
@Mixin(RenderTarget.class)
abstract class RenderTargetRenderScaleMixin {
    @Inject(method = "_bindWrite", at = @At("RETURN"))
    private void antimatter$scaleViewport(boolean setViewport, CallbackInfo ci) {
        if (RenderScale.swapped) {
            RenderScale.bound((RenderTarget) (Object) this, setViewport);
        }
    }
}
