package ee.vance.antimatter.mixin.distantland;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The picture that holds the colour of every light level: distant land is lit by it too. */
@Mixin(LightTexture.class)
public interface LandLightAccess {
    @Accessor("lightTexture")
    DynamicTexture antimatter$texture();
}
