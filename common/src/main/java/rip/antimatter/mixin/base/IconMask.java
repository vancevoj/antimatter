package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(TextureAtlasSprite.class)
abstract class IconMask {
    @Inject(method="generateMipmaps",at=@At("RETURN"))
    private void am$mask(CallbackInfo ci) {
        if (Feature.GUI_ATLAS.on()) rip.antimatter.entity.Items.remember((TextureAtlasSprite)(Object)this);
    }
}
