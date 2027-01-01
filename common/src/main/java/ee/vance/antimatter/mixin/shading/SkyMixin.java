package ee.vance.antimatter.mixin.shading;

import ee.vance.antimatter.shading.Shaders;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class SkyMixin {
    @Inject(method = "renderSky(FI)V", at = @At("HEAD"), cancellable = true)
    private void am$sky(float partial, int pass, CallbackInfo ci) {
        if (Shaders.sky()) ci.cancel();
    }

    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void am$clouds(float partial, int pass, double x, double y, double z, CallbackInfo ci) {
        if (Shaders.active() && Shaders.enabled().clouds()) ci.cancel();
    }
}
