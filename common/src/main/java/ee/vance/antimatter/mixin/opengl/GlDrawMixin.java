package ee.vance.antimatter.mixin.opengl;

import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlRenderPass;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.GlLean;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Before every draw: only what changed is told to the driver. */
@Mixin(GlCommandEncoder.class)
abstract class GlDrawMixin {
    @Inject(method = "setupDraw", at = @At("HEAD"), cancellable = true)
    private void antimatter$lean(GlRenderPass pass, CallbackInfo ci) {
        if (!Feature.GL_LEAN.on()) {
            GlLean.off();
            return;
        }
        GlLean.setup((GlCommandEncoder) (Object) this, pass);
        ci.cancel();
    }
}
