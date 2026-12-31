package ee.vance.antimatter.mixin.distantland;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A block texture's picture: distant land has the mean colour of it. */
@Mixin(SpriteContents.class)
public interface LandSpriteAccess {
    @Accessor("originalImage")
    NativeImage antimatter$image();
}
