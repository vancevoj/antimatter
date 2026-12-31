package ee.vance.antimatter.mixin.animtex;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Replays a held-back animation upload: vanilla's own per-mip upload of the sprite region. */
@Mixin(SpriteContents.class)
public interface SpriteContentsUpload {
    @Invoker("upload")
    void antimatter$upload(int x, int y, int frameX, int frameY, NativeImage[] atlasData);
}
