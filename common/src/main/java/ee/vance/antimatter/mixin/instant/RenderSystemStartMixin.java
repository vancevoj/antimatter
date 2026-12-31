package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.start.Start;
import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The render thread was named when the first window opened; naming it again is fine as long as it is the same. */
@Mixin(RenderSystem.class)
abstract class RenderSystemStartMixin {
    @Inject(method = "initRenderThread", at = @At("HEAD"), cancellable = true)
    private static void antimatter$same(CallbackInfo ci) {
        Start.awake();
        if (RenderSystem.isOnRenderThread()) ci.cancel();
    }
}
