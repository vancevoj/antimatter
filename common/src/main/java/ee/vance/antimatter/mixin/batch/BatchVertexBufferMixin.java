package ee.vance.antimatter.mixin.batch;

import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.batch.Batcher;
import ee.vance.antimatter.batch.DrawStats;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Retained draws: pending order-free runs first. Also the draw call counter. */
@Mixin(VertexBuffer.class)
public abstract class BatchVertexBufferMixin {
    @Inject(method = "drawWithShader(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lnet/minecraft/client/renderer/ShaderInstance;)V", at = @At("HEAD"))
    private void antimatter$withShader(Matrix4f modelView, Matrix4f projection, ShaderInstance shader, CallbackInfo ci) {
        if (Batcher.hasPending() && !Batcher.flushing()) {
            Batcher.flushBeforeForeignDraw();
        }
    }

    @Inject(method = "draw", at = @At("HEAD"))
    private void antimatter$draw(CallbackInfo ci) {
        DrawStats.frameDraws++;
        if (Batcher.hasPending() && !Batcher.flushing()) {
            Batcher.flushBeforeForeignDraw();
        }
    }
}
