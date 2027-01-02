package rip.antimatter.mixin.instant;

import rip.antimatter.start.TitleShots;
import net.minecraft.client.gui.components.SplashRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The yellow line is another one at every start: it is not in the picture of the title. */
@Mixin(SplashRenderer.class)
abstract class SplashShotMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void antimatter$without(CallbackInfo ci) {
        if (TitleShots.line()) ci.cancel();
    }
}
