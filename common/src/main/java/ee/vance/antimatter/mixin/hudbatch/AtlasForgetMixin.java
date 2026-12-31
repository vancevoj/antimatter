package ee.vance.antimatter.mixin.hudbatch;

import ee.vance.antimatter.modern.GuiPieces;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pictures move to other places when their atlas is made anew. */
@Mixin(TextureAtlas.class)
abstract class AtlasForgetMixin {
    @Inject(method = "clearTextureData", at = @At("HEAD"))
    private void antimatter$forget(CallbackInfo ci) {
        GuiPieces.forget();
    }
}
