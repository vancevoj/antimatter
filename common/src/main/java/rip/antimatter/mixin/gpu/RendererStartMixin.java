package rip.antimatter.mixin.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rip.antimatter.core.Log;
import rip.antimatter.gpu.Gpu;

/** The driver is looked at before anything of Antimatter uses it. */
@Mixin(value = RenderSystem.class, remap = false)
abstract class RendererStartMixin {
    @Inject(method = "initRenderer", at = @At("RETURN"), require = 0)
    private static void antimatter$driver(int verbosity, boolean synchronous, CallbackInfo ci) {
        try {
            Gpu.caps();
        } catch (RuntimeException | LinkageError e) {
            Log.warn("The graphics driver could not be looked at yet: " + e);
        }
    }
}
