package ee.vance.antimatter.mixin.textlayout;

import ee.vance.antimatter.modern.TextCache;
import net.minecraft.client.gui.font.FontSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fonts loaded anew: kept layouts point at places in old textures. */
@Mixin(FontSet.class)
abstract class FontSetMixin {
    @Inject(method = {"resetTextures", "close"}, at = @At("HEAD"))
    private void antimatter$changed(CallbackInfo ci) {
        TextCache.fontsChanged();
    }
}
