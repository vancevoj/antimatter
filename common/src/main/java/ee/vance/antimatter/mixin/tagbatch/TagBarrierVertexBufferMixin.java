package ee.vance.antimatter.mixin.tagbatch;

import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.fx.TagBatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vertex buffer draws (sky, terrain, clouds, cached geometry) draw an open name tag run first. */
@Mixin(VertexBuffer.class)
public abstract class TagBarrierVertexBufferMixin {
    @Inject(method = "drawWithShader(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lnet/minecraft/client/renderer/ShaderInstance;)V", at = @At("HEAD"))
    private void antimatter$tagBarrier(CallbackInfo ci) {
        TagBatch.barrier("vertex buffer draw");
    }

    @Inject(method = "draw", at = @At("HEAD"))
    private void antimatter$tagBarrierDeep(CallbackInfo ci) {
        TagBatch.barrierDeep();
    }
}
