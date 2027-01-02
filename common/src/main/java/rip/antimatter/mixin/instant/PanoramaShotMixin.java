package rip.antimatter.mixin.instant;

import rip.antimatter.start.TitleShots;
import net.minecraft.client.renderer.Panorama;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The picture of the title for the next start is taken without what moves behind it. */
@Mixin(Panorama.class)
abstract class PanoramaShotMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void antimatter$away(CallbackInfo ci) {
        if (TitleShots.alone()) ci.cancel();
    }
}
