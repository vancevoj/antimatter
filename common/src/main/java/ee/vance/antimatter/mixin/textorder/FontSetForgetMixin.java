package ee.vance.antimatter.mixin.textorder;

import ee.vance.antimatter.modern.GuiText;
import net.minecraft.client.gui.font.FontSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The letters of a font are made anew. */
@Mixin(FontSet.class)
abstract class FontSetForgetMixin {
    @Inject(method = {"resetTextures", "close"}, at = @At("HEAD"))
    private void antimatter$forget(CallbackInfo ci) {
        GuiText.forget();
    }
}
