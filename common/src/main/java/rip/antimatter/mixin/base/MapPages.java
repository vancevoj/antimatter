package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.gui.MapItemRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.renderer.texture.TextureManager;

@Mixin(MapItemRenderer.class)
abstract class MapPages {
    @Shadow @Final private TextureManager textureManager;

    @Inject(method="clearLoadedMaps",at=@At("RETURN"))
    private void am$free(CallbackInfo ci) { rip.antimatter.entity.MapAtlas.clear(textureManager); }
}
