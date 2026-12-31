package ee.vance.antimatter.mixin.rendercore;

import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.rendercore.FastShader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla's retained-buffer draw (terrain, sky, clouds, replayed block entities): apply, draw and clear with nothing
 * between them, so its apply keeps the core's memory (an apply anywhere else is treated as foreign, see the apply).
 */
@Mixin(value = VertexBuffer.class, remap = false)
public abstract class VertexBufferCoreMixin {
    @Inject(method = "_drawWithShader", at = @At("HEAD"))
    private void antimatter$vboHead(CallbackInfo ci) {
        FastShader.inVboDraw = true;
    }

    @Inject(method = "_drawWithShader", at = @At("RETURN"))
    private void antimatter$vboReturn(CallbackInfo ci) {
        FastShader.inVboDraw = false;
    }
}
