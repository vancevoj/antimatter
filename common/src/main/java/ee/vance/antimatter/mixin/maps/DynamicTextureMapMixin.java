package ee.vance.antimatter.mixin.maps;

import com.mojang.blaze3d.platform.TextureUtil;
import ee.vance.antimatter.maps.MapTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A map's own texture gets its GL storage on first use (see {@link MapTexture}); every other DynamicTexture as vanilla. */
@Mixin(DynamicTexture.class)
public abstract class DynamicTextureMapMixin {
    @Redirect(method = "<init>(IIZ)V", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/TextureUtil;prepareImage(III)V"))
    private void antimatter$deferMapStorage(int id, int width, int height) {
        if ((Object) this instanceof MapTexture map) {
            map.deferPrepare();
            return;
        }
        TextureUtil.prepareImage(id, width, height);
    }
}
