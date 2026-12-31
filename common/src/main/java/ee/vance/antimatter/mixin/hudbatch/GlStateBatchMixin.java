package ee.vance.antimatter.mixin.hudbatch;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.hud.SpriteBatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Flush points of the HUD sprite batch at the GL wrapper: any state setter, binding, upload, read back or clear draws
 * the queue first, while the state is still the queue's. A draw that arrives here with work still queued came by a
 * path without a flush point: the queue is drawn with its bindings restored and batching turns off.
 */
@Mixin(GlStateManager.class)
public abstract class GlStateBatchMixin {
    @Inject(method = "_disableScissorTest()V", at = @At("HEAD"), remap = false)
    private static void antimatter$disableScissorTest(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_enableScissorTest()V", at = @At("HEAD"), remap = false)
    private static void antimatter$enableScissorTest(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_scissorBox(IIII)V", at = @At("HEAD"), remap = false)
    private static void antimatter$scissorBox(int a, int b, int c, int d, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_disableDepthTest()V", at = @At("HEAD"), remap = false)
    private static void antimatter$disableDepthTest(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_enableDepthTest()V", at = @At("HEAD"), remap = false)
    private static void antimatter$enableDepthTest(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_depthFunc(I)V", at = @At("HEAD"), remap = false)
    private static void antimatter$depthFunc(int a, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_depthMask(Z)V", at = @At("HEAD"), remap = false)
    private static void antimatter$depthMask(boolean a, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_blendFunc(II)V", at = @At("HEAD"), remap = false)
    private static void antimatter$blendFunc(int a, int b, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_blendFuncSeparate(IIII)V", at = @At("HEAD"), remap = false)
    private static void antimatter$blendFuncSeparate(int a, int b, int c, int d, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_blendEquation(I)V", at = @At("HEAD"), remap = false)
    private static void antimatter$blendEquation(int a, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_glUseProgram(I)V", at = @At("HEAD"), remap = false)
    private static void antimatter$glUseProgram(int a, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_glBindBuffer(II)V", at = @At("HEAD"), remap = false)
    private static void antimatter$glBindBuffer(int a, int b, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_glBindVertexArray(I)V", at = @At("HEAD"), remap = false)
    private static void antimatter$glBindVertexArray(int a, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_glBindFramebuffer(II)V", at = @At("HEAD"), remap = false)
    private static void antimatter$glBindFramebuffer(int a, int b, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_enableCull()V", at = @At("HEAD"), remap = false)
    private static void antimatter$enableCull(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_disableCull()V", at = @At("HEAD"), remap = false)
    private static void antimatter$disableCull(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_polygonMode(II)V", at = @At("HEAD"), remap = false)
    private static void antimatter$polygonMode(int a, int b, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_enablePolygonOffset()V", at = @At("HEAD"), remap = false)
    private static void antimatter$enablePolygonOffset(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_disablePolygonOffset()V", at = @At("HEAD"), remap = false)
    private static void antimatter$disablePolygonOffset(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_polygonOffset(FF)V", at = @At("HEAD"), remap = false)
    private static void antimatter$polygonOffset(float a, float b, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_enableColorLogicOp()V", at = @At("HEAD"), remap = false)
    private static void antimatter$enableColorLogicOp(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_disableColorLogicOp()V", at = @At("HEAD"), remap = false)
    private static void antimatter$disableColorLogicOp(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_logicOp(I)V", at = @At("HEAD"), remap = false)
    private static void antimatter$logicOp(int a, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_viewport(IIII)V", at = @At("HEAD"), remap = false)
    private static void antimatter$viewport(int a, int b, int c, int d, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_colorMask(ZZZZ)V", at = @At("HEAD"), remap = false)
    private static void antimatter$colorMask(boolean a, boolean b, boolean c, boolean d, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_stencilFunc(III)V", at = @At("HEAD"), remap = false)
    private static void antimatter$stencilFunc(int a, int b, int c, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_stencilMask(I)V", at = @At("HEAD"), remap = false)
    private static void antimatter$stencilMask(int a, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_stencilOp(III)V", at = @At("HEAD"), remap = false)
    private static void antimatter$stencilOp(int a, int b, int c, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_clear(IZ)V", at = @At("HEAD"), remap = false)
    private static void antimatter$clear(int a, boolean b, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_glCopyTexSubImage2D(IIIIIIII)V", at = @At("HEAD"), remap = false)
    private static void antimatter$glCopyTexSubImage2D(int a, int b, int c, int d, int e, int f, int g, int h, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = {"_texParameter(IIF)V", "_texParameter(III)V"}, at = @At("HEAD"), remap = false)
    private static void antimatter$texParameter(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_texImage2D", at = @At("HEAD"), remap = false)
    private static void antimatter$texImage(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_texSubImage2D", at = @At("HEAD"), remap = false)
    private static void antimatter$texSubImage(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = {"_readPixels(IIIIIILjava/nio/ByteBuffer;)V", "_readPixels(IIIIIIJ)V"}, at = @At("HEAD"), remap = false)
    private static void antimatter$readPixels(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_glBlitFrameBuffer", at = @At("HEAD"), remap = false)
    private static void antimatter$blitFramebuffer(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    /** NeoForge's state restore sets enables without the setters above. */
    @Inject(method = {"_restoreGlState", "_glFramebufferTexture2D", "_deleteTexture", "_deleteTextures", "_glDrawPixels"}, at = @At("HEAD"), remap = false)
    private static void antimatter$restoreOrDelete(CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_bindTexture(I)V", at = @At("HEAD"), remap = false)
    private static void antimatter$bindTexture(int id, CallbackInfo ci) {
        SpriteBatch.flush();
    }

    @Inject(method = "_drawElements(IIIJ)V", at = @At("HEAD"), remap = false)
    private static void antimatter$drawElements(int mode, int count, int type, long indices, CallbackInfo ci) {
        SpriteBatch.flushDeep();
    }
}
