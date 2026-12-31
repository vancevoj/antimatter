package ee.vance.antimatter.mixin.drc;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.drc.Layering;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracks the blend state the game asks for while the hand and HUD draw, so the alpha channel can carry the world's transmittance. */
@Mixin(GlStateManager.class)
abstract class GlStateManagerDrcMixin {
    @Inject(method = "_enableBlend", at = @At("TAIL"))
    private static void antimatter$drcEnableBlend(CallbackInfo ci) {
        if (Layering.active) {
            Layering.onEnableBlend(true);
        }
    }

    @Inject(method = "_disableBlend", at = @At("TAIL"))
    private static void antimatter$drcDisableBlend(CallbackInfo ci) {
        if (Layering.active) {
            Layering.onEnableBlend(false);
        }
    }

    @Inject(method = "_blendFunc", at = @At("TAIL"))
    private static void antimatter$drcBlendFunc(int src, int dst, CallbackInfo ci) {
        if (Layering.active) {
            Layering.onBlendFunc(src, dst);
        }
    }

    @Inject(method = "_blendFuncSeparate", at = @At("TAIL"))
    private static void antimatter$drcBlendFuncSeparate(int srcRgb, int dstRgb, int srcA, int dstA, CallbackInfo ci) {
        if (Layering.active) {
            Layering.onBlendFuncSeparate(srcRgb, dstRgb, srcA, dstA);
        }
    }

    @Inject(method = "_blendEquation", at = @At("TAIL"))
    private static void antimatter$drcBlendEquation(int mode, CallbackInfo ci) {
        if (Layering.active) {
            Layering.onBlendEquation(mode);
        }
    }

    @Inject(method = "_colorMask", at = @At("TAIL"))
    private static void antimatter$drcColorMask(boolean r, boolean g, boolean b, boolean a, CallbackInfo ci) {
        if (Layering.active) {
            Layering.onColorMask(r, g, b, a);
        }
    }

    @Inject(method = "_glBindFramebuffer", at = @At("HEAD"))
    private static void antimatter$drcBind(int target, int framebuffer, CallbackInfo ci) {
        if (Layering.active) {
            Layering.onBind(target, framebuffer);
        }
    }

    @Inject(method = "_drawElements", at = @At("HEAD"))
    private static void antimatter$drcDraw(int mode, int count, int type, long indices, CallbackInfo ci) {
        if (Layering.active) {
            Layering.beforeDraw();
        }
    }

    @Inject(method = "_clear", at = @At("HEAD"))
    private static void antimatter$drcClear(int mask, boolean checkError, CallbackInfo ci) {
        if (Layering.live) {
            Layering.onClear(mask);
        }
    }
}
