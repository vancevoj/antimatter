package ee.vance.antimatter.mixin.batch;

import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.batch.Batcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Immediate draws (tesselator users, blits, particles, sky): pending order-free runs first. */
@Mixin(BufferUploader.class)
public abstract class BatchDrawMixin {
    @Inject(method = {"drawWithShader", "draw"}, at = @At("HEAD"))
    private static void antimatter$draw(MeshData meshData, CallbackInfo ci) {
        if (Batcher.hasPending() && !Batcher.flushing()) {
            Batcher.flushBeforeForeignDraw();
        }
    }
}
