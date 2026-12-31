package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.modern.MovingTextures;
import ee.vance.antimatter.modern.Occlusion;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Where the block atlas holds moving textures, and that they got their next pictures: holes in land may have opened (Occlusion). */
@Mixin(TextureAtlas.class)
abstract class AtlasFramesMixin {
    @Shadow @Final private Identifier location;
    @Shadow private List<TextureAtlasSprite> sprites;
    @Shadow private int width;
    @Shadow private int height;

    @Inject(method = "upload", at = @At("RETURN"))
    private void antimatter$places(SpriteLoader.Preparations preparations, CallbackInfo ci) {
        if (location.equals(TextureAtlas.LOCATION_BLOCKS)) MovingTextures.of(sprites, width, height);
    }

    @Inject(method = "uploadAnimationFrames", at = @At("HEAD"))
    private void antimatter$frames(CallbackInfo ci) {
        if (location.equals(TextureAtlas.LOCATION_BLOCKS)) Occlusion.textures();
    }
}
