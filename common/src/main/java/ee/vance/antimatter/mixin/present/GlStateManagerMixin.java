package ee.vance.antimatter.mixin.present;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.present.DirectPresent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracks what a framebuffer 0 bind means (main target or window) and catches draws into the window mid-frame. */
@Mixin(GlStateManager.class)
abstract class GlStateManagerMixin {
    @Inject(method = "_glBindFramebuffer", at = @At("HEAD"))
    private static void antimatter$bind(int target, int framebuffer, CallbackInfo ci) {
        if (DirectPresent.active) {
            DirectPresent.onBindGuarded(target, framebuffer);
        }
    }

    @Inject(method = "_drawElements", at = @At("HEAD"))
    private static void antimatter$draw(int mode, int count, int type, long indices, CallbackInfo ci) {
        if (DirectPresent.active && DirectPresent.bind == DirectPresent.BIND_SCREEN) {
            DirectPresent.onDrawGuarded();
        }
    }

    @Inject(method = "_clear", at = @At("HEAD"))
    private static void antimatter$clear(int mask, boolean checkError, CallbackInfo ci) {
        if (DirectPresent.active && DirectPresent.bind == DirectPresent.BIND_SCREEN) {
            DirectPresent.onDrawGuarded();
        }
    }
}
