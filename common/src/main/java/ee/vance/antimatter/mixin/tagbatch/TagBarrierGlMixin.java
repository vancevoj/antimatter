package ee.vance.antimatter.mixin.tagbatch;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.fx.TagBatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Target, viewport, clear, blit and read changes draw an open name tag run first. */
@Mixin(GlStateManager.class)
public abstract class TagBarrierGlMixin {
    @Inject(method = "_glBindFramebuffer", at = @At("HEAD"))
    private static void antimatter$tagBind(CallbackInfo ci) {
        TagBatch.barrier("framebuffer bind");
    }

    @Inject(method = "_viewport", at = @At("HEAD"))
    private static void antimatter$tagViewport(CallbackInfo ci) {
        TagBatch.barrier("viewport");
    }

    @Inject(method = "_clear", at = @At("HEAD"))
    private static void antimatter$tagClear(CallbackInfo ci) {
        TagBatch.barrier("clear");
    }

    @Inject(method = "_glBlitFrameBuffer", at = @At("HEAD"))
    private static void antimatter$tagBlit(CallbackInfo ci) {
        TagBatch.barrier("blit");
    }

    @Inject(method = {"_readPixels(IIIIIILjava/nio/ByteBuffer;)V", "_readPixels(IIIIIIJ)V"}, at = @At("HEAD"))
    private static void antimatter$tagRead(CallbackInfo ci) {
        TagBatch.barrier("read");
    }

    @Inject(method = "_drawElements", at = @At("HEAD"))
    private static void antimatter$tagRawDraw(CallbackInfo ci) {
        TagBatch.rawDraw();
    }
}
