package ee.vance.antimatter.mixin.animtex;

import ee.vance.antimatter.fx.Animations;
import net.minecraft.client.renderer.texture.TextureMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextureMap.class)
abstract class TextureMapMixin {
    @Inject(method = "updateAnimations", at = @At("HEAD"), cancellable = true)
    private void am$update(CallbackInfo ci) { if (Animations.update((TextureMap) (Object) this)) ci.cancel(); }
}
