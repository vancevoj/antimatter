package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.Dark;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Other resource packs: the changed pictures are made again from theirs. */
@Mixin(TextureAtlas.class)
abstract class DarkForgetMixin {
    @Inject(method = "clearTextureData", at = @At("HEAD"))
    private void antimatter$forget(CallbackInfo ci) {
        Dark.forget();
    }
}
