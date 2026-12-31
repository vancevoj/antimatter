package ee.vance.antimatter.mixin.atlascache;

import com.mojang.blaze3d.platform.NativeImage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The image's native pixel address, for the atlas cache's bulk copies. */
@Mixin(NativeImage.class)
public interface NativeImageAccess {
    @Accessor("pixels")
    long antimatter$pixels();
}
