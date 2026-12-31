package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.gl.*;
import net.minecraft.client.renderer.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What the Tessellator collected goes to the batches instead of straight to OpenGL. */
@Mixin(WorldVertexBufferUploader.class)
abstract class UploaderMixin {
    @Inject(method = "draw", at = @At("HEAD"), cancellable = true)
    private void am$draw(WorldRenderer b, CallbackInfo ci) {
        if (b.getVertexCount() > 0) {
            Layout l = ((Formats.Has) b.getVertexFormat()).am$layout();
            if (!l.known) return;
            GL.draw(b.getDrawMode(), b.getByteBuffer(), b.getVertexCount(), l);
            if (l.color >= 0) GlStateManager.resetColor();
        }
        b.reset();
        ci.cancel();
    }
}
