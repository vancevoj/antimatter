package ee.vance.antimatter.mixin.windowclear;

import com.mojang.blaze3d.pipeline.RenderTarget;
import ee.vance.antimatter.frame.WindowClear;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(RenderTarget.class)
abstract class RenderTargetWindowClearMixin {
    @Shadow @Final private float[] clearChannels;

    @Inject(method = "clear", at = @At("RETURN"))
    private void antimatter$cleared(boolean checkError, CallbackInfo ci) {
        WindowClear.cleared((RenderTarget) (Object) this, clearChannels);
    }

    @ModifyArg(method = "_blitToScreen", index = 3, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/GlStateManager;_colorMask(ZZZZ)V", ordinal = 0, remap = false))
    private boolean antimatter$writeOpaqueWindow(boolean alpha) {
        return alpha || WindowClear.wholePixel((RenderTarget) (Object) this);
    }
}
