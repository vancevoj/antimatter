package ee.vance.antimatter.mixin.replay;

import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sentinel: renderers that keep their own VBOs. */
@Mixin(VertexBuffer.class)
public abstract class TaintVertexBufferMixin {
    @Inject(require = 0, method = {"drawWithShader", "draw", "bind", "upload"}, at = @At("HEAD"))
    private void antimatter$vbo(CallbackInfo ci) {
        if (Taint.on) {
            Taint.mark(Taint.GL);
        }
    }
}
