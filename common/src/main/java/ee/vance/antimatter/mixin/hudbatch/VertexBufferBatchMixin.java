package ee.vance.antimatter.mixin.hudbatch;

import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.hud.SpriteBatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Kept vertex buffers (sky, clouds, mods): the queued sprites first, before the buffer is bound, filled or drawn. */
@Mixin(value = VertexBuffer.class, remap = false)
public abstract class VertexBufferBatchMixin {
    @Inject(method = {"bind", "upload", "uploadIndexBuffer", "drawWithShader", "draw"}, at = @At("HEAD"))
    private void antimatter$otherBuffer(CallbackInfo ci) {
        SpriteBatch.flush();
    }
}
