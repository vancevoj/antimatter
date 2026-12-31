package ee.vance.antimatter.mixin.terrain;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.terrain.DistantSurface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** End a quiet stretch between the opaque pass and the translucent pass before any draw. */
@Mixin(GlStateManager.class)
public abstract class SurfaceDrawMixin {
    @Inject(method = "_clear", at = @At("HEAD"))
    private static void antimatter$beforeClear(int mask, boolean checkError, CallbackInfo ci) {
        DistantSurface.beforeClear(ee.vance.antimatter.gpu.gl.GlGuest.vanillaDrawFramebuffer(), (mask & 256) != 0);
    }

    @Inject(method = "_drawElements", at = @At("HEAD"))
    private static void antimatter$beforeElements(CallbackInfo ci) {
        DistantSurface.beforeElements();
    }

    @Inject(method = {"_glBlitFrameBuffer", "_glCopyTexSubImage2D",
            "_glDrawPixels", "_readPixels"}, at = @At("HEAD"))
    private static void antimatter$beforeWorldDraw(CallbackInfo ci) {
        DistantSurface.interrupt();
    }
}
