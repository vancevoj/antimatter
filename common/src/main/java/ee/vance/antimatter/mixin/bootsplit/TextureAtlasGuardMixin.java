package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.Deferred;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** An atlas without its first upload would throw: mods may ask before the background load came to it. */
@Mixin(TextureAtlas.class)
abstract class TextureAtlasGuardMixin {
    @Shadow private java.util.Map<ResourceLocation, TextureAtlasSprite> texturesByName;

    @Inject(method = "getSprite", at = @At("HEAD"))
    private void antimatter$loaded(ResourceLocation name, CallbackInfoReturnable<TextureAtlasSprite> ci) {
        if (texturesByName.isEmpty()) {
            Deferred.textureNeeded();
        }
    }
}
