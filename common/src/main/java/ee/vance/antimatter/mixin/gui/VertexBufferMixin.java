package ee.vance.antimatter.mixin.gui;

import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.gui.IconAtlas;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Retained draws: queued icons first, then the caller's vertex array is bound again. */
@Mixin(VertexBuffer.class)
public abstract class VertexBufferMixin {
    @Inject(method = "drawWithShader(Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lnet/minecraft/client/renderer/ShaderInstance;)V", at = @At("HEAD"))
    private void antimatter$withShader(Matrix4f modelView, Matrix4f projection, ShaderInstance shader, CallbackInfo ci) {
        if (IconAtlas.safeFlush(false)) {
            ((VertexBuffer) (Object) this).bind();
        }
    }

    @Inject(method = "draw", at = @At("HEAD"))
    private void antimatter$draw(CallbackInfo ci) {
        if (IconAtlas.capturing) {
            IconAtlas.captureDraws++;
        } else {
            IconAtlas.safeFlush(true);
        }
    }
}
