package ee.vance.antimatter.mixin.cleanmask;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.RenderTargetDescriptor;
import ee.vance.antimatter.modern.CleanMask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** gpu.cleanMask, see {@link CleanMask}. */
@Mixin(RenderTargetDescriptor.class)
abstract class EmptyMaskMixin {
    @Inject(method = "prepare(Lcom/mojang/blaze3d/pipeline/RenderTarget;)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$empty(RenderTarget picture, CallbackInfo ci) {
        if (CleanMask.empty((RenderTargetDescriptor) (Object) this, picture)) ci.cancel();
    }

    @Inject(method = "prepare(Lcom/mojang/blaze3d/pipeline/RenderTarget;)V", at = @At("TAIL"))
    private void antimatter$emptied(RenderTarget picture, CallbackInfo ci) {
        CleanMask.emptied((RenderTargetDescriptor) (Object) this, picture);
    }
}
