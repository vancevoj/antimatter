package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.texture.TextureMap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(TextureMap.class)
abstract class IconReload {
    @Inject(method="loadTextureAtlas",at=@At("HEAD"))
    private void am$clear(CallbackInfo ci) {
        rip.antimatter.entity.Items.clear();
        rip.antimatter.entity.IconAtlas.clear();
    }
}
