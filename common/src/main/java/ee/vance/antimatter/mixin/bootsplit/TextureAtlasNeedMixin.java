package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.FirstLoad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** All atlases but the one of the interface belong to the second part of the first load. */
@Mixin(TextureAtlas.class)
abstract class TextureAtlasNeedMixin {
    @Shadow private @Nullable TextureAtlasSprite missingSprite;

    @Inject(method = {"getSprite", "missingSprite", "getTexture"}, at = @At("HEAD"))
    private void antimatter$need(CallbackInfoReturnable<?> cir) {
        if (missingSprite == null) FirstLoad.need();
    }
}
