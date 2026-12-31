package ee.vance.antimatter.mixin.leaves;

import ee.vance.antimatter.terrain.LeafTextures;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(TextureAtlas.class)
abstract class LeafAtlasMixin {
    @ModifyVariable(method = "upload", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private SpriteLoader.Preparations antimatter$leafTextures(SpriteLoader.Preparations prepared) {
        return LeafTextures.prepare((TextureAtlas) (Object) this, prepared);
    }
}
