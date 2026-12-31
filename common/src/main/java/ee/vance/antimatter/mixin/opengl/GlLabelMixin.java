package ee.vance.antimatter.mixin.opengl;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.GlLean;
import java.util.function.Supplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every pass and every group in it gets a name for graphics debuggers; without one nobody reads them. */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlDebugLabel$Core")
abstract class GlLabelMixin {
    /** Names opened, so that a switch in between never closes one that was not opened. */
    private int antimatter$open;

    @Inject(method = "pushDebugGroup", at = @At("HEAD"), cancellable = true)
    private void antimatter$push(Supplier<String> label, CallbackInfo ci) {
        if (Feature.GL_LEAN.on() && GlLean.unnamed()) ci.cancel();
        else antimatter$open++;
    }

    @Inject(method = "popDebugGroup", at = @At("HEAD"), cancellable = true)
    private void antimatter$pop(CallbackInfo ci) {
        if (antimatter$open == 0) ci.cancel();
        else antimatter$open--;
    }
}
