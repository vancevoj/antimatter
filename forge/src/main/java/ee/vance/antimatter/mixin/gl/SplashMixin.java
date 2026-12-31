package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.forge.FontGL;
import ee.vance.antimatter.gl.GL;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class SplashMixin {
    @Inject(method = "startGame", at = @At("HEAD"), require = 1, allow = 1)
    private void am$beforeSplash(CallbackInfo ci) {
        FontGL.loading(true);
    }

    @Inject(method = "startGame", at = @At("RETURN"), require = 1, allow = 1)
    private void am$afterSplash(CallbackInfo ci) {
        FontGL.loading(false);
        if (Feature.GL.on()) GL.afterSplash();
    }
}
