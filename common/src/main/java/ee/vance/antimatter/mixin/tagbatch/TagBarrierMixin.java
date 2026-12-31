package ee.vance.antimatter.mixin.tagbatch;

import com.mojang.blaze3d.vertex.BufferUploader;
import ee.vance.antimatter.fx.TagBatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Any other draw through the uploader draws an open name tag run first. */
@Mixin(BufferUploader.class)
public abstract class TagBarrierMixin {
    @Inject(method = "drawWithShader", at = @At("HEAD"))
    private static void antimatter$tagBarrier(CallbackInfo ci) {
        TagBatch.barrier("uploader draw");
    }

    @Inject(method = "draw", at = @At("HEAD"))
    private static void antimatter$tagBarrierDeep(CallbackInfo ci) {
        TagBatch.barrierDeep();
    }
}
