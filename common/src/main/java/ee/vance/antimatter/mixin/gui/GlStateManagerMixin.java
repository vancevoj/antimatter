package ee.vance.antimatter.mixin.gui;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.gui.IconAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Queued icons draw into the target, viewport and scissor box they were queued under, and before anything clears or
 * reads that target.
 */
@Mixin(GlStateManager.class)
public abstract class GlStateManagerMixin {
    @Inject(method = "_glBindFramebuffer", at = @At("HEAD"))
    private static void antimatter$bind(int target, int framebuffer, CallbackInfo ci) {
        IconAtlas.safeFlush(true);
    }

    // Renderers that skip every vanilla draw path still bind a program or issue elements through GlStateManager.
    @Inject(method = "_glUseProgram", at = @At("HEAD"))
    private static void antimatter$program(int program, CallbackInfo ci) {
        IconAtlas.safeFlush(true);
    }

    @Inject(method = "_drawElements", at = @At("HEAD"))
    private static void antimatter$drawElements(int mode, int count, int type, long indices, CallbackInfo ci) {
        IconAtlas.safeFlush(true);
    }

    @Inject(method = "_viewport", at = @At("HEAD"))
    private static void antimatter$viewport(int x, int y, int w, int h, CallbackInfo ci) {
        IconAtlas.safeFlush(true);
    }

    @Inject(method = "_scissorBox", at = @At("HEAD"))
    private static void antimatter$scissor(int x, int y, int w, int h, CallbackInfo ci) {
        IconAtlas.safeFlush(true);
    }

    @Inject(method = "_clear", at = @At("HEAD"))
    private static void antimatter$clear(int mask, boolean checkError, CallbackInfo ci) {
        IconAtlas.safeFlush(true);
    }

    @Inject(method = "_glBlitFrameBuffer", at = @At("HEAD"))
    private static void antimatter$blit(int a, int b, int c, int d, int e, int f, int g, int h, int mask, int filter, CallbackInfo ci) {
        IconAtlas.safeFlush(true);
    }

    @Inject(method = "_readPixels(IIIIIILjava/nio/ByteBuffer;)V", at = @At("HEAD"))
    private static void antimatter$read(int x, int y, int w, int h, int format, int type, java.nio.ByteBuffer pixels, CallbackInfo ci) {
        IconAtlas.safeFlush(true);
    }

    @Inject(method = "_readPixels(IIIIIIJ)V", at = @At("HEAD"))
    private static void antimatter$readPbo(int x, int y, int w, int h, int format, int type, long pixels, CallbackInfo ci) {
        IconAtlas.safeFlush(true);
    }
}
