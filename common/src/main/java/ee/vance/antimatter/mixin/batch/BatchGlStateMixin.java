package ee.vance.antimatter.mixin.batch;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.batch.Batcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Target, viewport, scissor, clear, copy, read, program and raw element draws: pending order-free runs first. */
@Mixin(GlStateManager.class)
public abstract class BatchGlStateMixin {
    private static void antimatter$flush() {
        if (Batcher.hasPending() && !Batcher.flushing()) {
            Batcher.flushBeforeForeignDraw();
        }
    }

    @Inject(method = "_glBindFramebuffer", at = @At("HEAD"))
    private static void antimatter$bind(int target, int framebuffer, CallbackInfo ci) {
        antimatter$flush();
    }

    @Inject(method = "_viewport", at = @At("HEAD"))
    private static void antimatter$viewport(int x, int y, int w, int h, CallbackInfo ci) {
        antimatter$flush();
    }

    @Inject(method = "_scissorBox", at = @At("HEAD"))
    private static void antimatter$scissor(int x, int y, int w, int h, CallbackInfo ci) {
        antimatter$flush();
    }

    @Inject(method = "_clear", at = @At("HEAD"))
    private static void antimatter$clear(int mask, boolean checkError, CallbackInfo ci) {
        antimatter$flush();
    }

    @Inject(method = "_glBlitFrameBuffer", at = @At("HEAD"))
    private static void antimatter$blit(int a, int b, int c, int d, int e, int f, int g, int h, int mask, int filter, CallbackInfo ci) {
        antimatter$flush();
    }

    @Inject(method = "_readPixels(IIIIIILjava/nio/ByteBuffer;)V", at = @At("HEAD"))
    private static void antimatter$read(int x, int y, int w, int h, int format, int type, java.nio.ByteBuffer pixels, CallbackInfo ci) {
        antimatter$flush();
    }

    @Inject(method = "_glUseProgram", at = @At("HEAD"))
    private static void antimatter$program(int program, CallbackInfo ci) {
        antimatter$flush();
    }

    @Inject(method = "_drawElements", at = @At("HEAD"))
    private static void antimatter$drawElements(int mode, int count, int type, long indices, CallbackInfo ci) {
        antimatter$flush();
    }
}
