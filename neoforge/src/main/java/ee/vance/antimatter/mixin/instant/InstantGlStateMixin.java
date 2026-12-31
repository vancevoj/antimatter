package ee.vance.antimatter.mixin.instant;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.boot.InstantHome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every draw and clear of the game passes here; recorded only while the home screen is being recorded. */
@Mixin(GlStateManager.class)
public abstract class InstantGlStateMixin {
    @Inject(method = "_drawElements", at = @At("HEAD"))
    private static void antimatter$draw(int mode, int count, int type, long indices, CallbackInfo ci) {
        if (InstantHome.capture != null) {
            InstantHome.capture.onDraw(mode, count, type, indices);
        }
    }

    @Inject(method = "_glBlitFrameBuffer", at = @At("HEAD"))
    private static void antimatter$blit(int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1, int mask, int filter, CallbackInfo ci) {
        if (InstantHome.capture != null) {
            InstantHome.capture.onBlit(sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, mask, filter);
        }
    }

    @Inject(method = "_glCopyTexSubImage2D", at = @At("HEAD"))
    private static void antimatter$copy(int target, int level, int xoff, int yoff, int x, int y, int w, int h, CallbackInfo ci) {
        if (InstantHome.capture != null) {
            InstantHome.capture.onCopyTexture();
        }
    }

    @Inject(method = "_clear", at = @At("HEAD"))
    private static void antimatter$clear(int mask, boolean checkError, CallbackInfo ci) {
        if (InstantHome.capture != null) {
            InstantHome.capture.onClear(mask);
        }
    }
}
