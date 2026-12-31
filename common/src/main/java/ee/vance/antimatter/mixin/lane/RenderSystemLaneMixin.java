package ee.vance.antimatter.mixin.lane;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.lane.Lane;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The drawing thread may do what only the render thread may; the game thread waits for the picture before it does. */
@Mixin(RenderSystem.class)
public abstract class RenderSystemLaneMixin {
    @Inject(method = "assertOnRenderThread", at = @At("HEAD"), cancellable = true)
    private static void antimatter$either(CallbackInfo ci) {
        if (Lane.here()) ci.cancel();
        else Lane.join();
    }
}
