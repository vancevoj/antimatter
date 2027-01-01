package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.blur.MenuBlur;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class BlurResourcesMixin {
    @Inject(method = {"reloadShaders", "close"}, at = @At("HEAD"))
    private void antimatter$closeBlur(CallbackInfo ci) {
        MenuBlur.close();
    }
}
