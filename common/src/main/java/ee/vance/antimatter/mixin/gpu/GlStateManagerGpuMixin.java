package ee.vance.antimatter.mixin.gpu;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.gpu.gl.GlGuest;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * GPU layer: follows every framebuffer bind vanilla (and any mod using GlStateManager) makes, so the GL backend can put
 * vanilla's bindings back after its own passes without asking GL. Two int writes per bind. Always applied.
 */
@Mixin(GlStateManager.class)
abstract class GlStateManagerGpuMixin {
    @Inject(method = "_glBindFramebuffer", at = @At("TAIL"))
    private static void antimatter$gpuBind(int target, int framebuffer, CallbackInfo ci) {
        GlGuest.onVanillaBind(target, framebuffer);
        ee.vance.antimatter.frame.WindowClear.bound(framebuffer);
    }
}
