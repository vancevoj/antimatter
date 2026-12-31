package ee.vance.antimatter.mixin.present;

import com.mojang.blaze3d.pipeline.RenderTarget;
import ee.vance.antimatter.present.DirectPresent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Every way to read the main target goes through copy-on-read first. */
@Mixin(RenderTarget.class)
abstract class RenderTargetMixin {
    @Inject(method = "getColorTextureId", at = @At("HEAD"))
    private void antimatter$color(CallbackInfoReturnable<Integer> cir) {
        DirectPresent.onRead((RenderTarget) (Object) this, "color texture read");
    }

    @Inject(method = "getDepthTextureId", at = @At("HEAD"))
    private void antimatter$depth(CallbackInfoReturnable<Integer> cir) {
        DirectPresent.onRead((RenderTarget) (Object) this, "depth texture read");
    }

    @Inject(method = "bindRead", at = @At("HEAD"))
    private void antimatter$bindRead(CallbackInfo ci) {
        DirectPresent.onRead((RenderTarget) (Object) this, "bindRead");
    }

    @Inject(method = "blitToScreen(IIZ)V", at = @At("HEAD"))
    private void antimatter$blit(int width, int height, boolean disableBlend, CallbackInfo ci) {
        DirectPresent.onRead((RenderTarget) (Object) this, "blitToScreen");
    }

    @Inject(method = "copyDepthFrom", at = @At("HEAD"))
    private void antimatter$copyDepth(RenderTarget other, CallbackInfo ci) {
        DirectPresent.onRead(other, "depth copy");
    }

    @Inject(method = "_bindWrite", at = @At("HEAD"))
    private void antimatter$bindWriteHead(boolean setViewport, CallbackInfo ci) {
        DirectPresent.mainBinding = DirectPresent.active && DirectPresent.isMain((RenderTarget) (Object) this);
    }

    @Inject(method = "_bindWrite", at = @At("RETURN"))
    private void antimatter$bindWriteReturn(boolean setViewport, CallbackInfo ci) {
        DirectPresent.mainBinding = false;
    }

    @Inject(method = "destroyBuffers", at = @At("HEAD"))
    private void antimatter$destroy(CallbackInfo ci) {
        DirectPresent.onDestroy((RenderTarget) (Object) this);
    }
}
