package ee.vance.antimatter.mixin.atlascache;

import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The sprite constructor SpriteLoader uses (protected), for sprites rebuilt from the atlas cache. */
@Mixin(TextureAtlasSprite.class)
public interface TextureAtlasSpriteInvoker {
    @Invoker("<init>")
    static TextureAtlasSprite antimatter$new(ResourceLocation atlas, SpriteContents contents, int width, int height, int x, int y) {
        throw new AssertionError();
    }
}
