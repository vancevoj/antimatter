package ee.vance.antimatter.mixin.leaves;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.terrain.LeafTextures;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.Stitcher;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;

/** Every texture has its place: leaves with filled gaps get some of the places that are left. */
@Mixin(SpriteLoader.class)
abstract class LeafAtlasMixin {
    @Shadow @Final private Identifier location;

    @ModifyExpressionValue(method = "stitch", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/SpriteLoader;getStitchedSprites(Lnet/minecraft/client/renderer/texture/Stitcher;II)Ljava/util/Map;"))
    private Map<Identifier, TextureAtlasSprite> antimatter$leaves(Map<Identifier, TextureAtlasSprite> sprites, @Local Stitcher<SpriteContents> places, @Local(argsOnly = true) int mipLevels) {
        LeafTextures.add(location, sprites, places.getWidth(), places.getHeight(), mipLevels);
        return sprites;
    }
}
