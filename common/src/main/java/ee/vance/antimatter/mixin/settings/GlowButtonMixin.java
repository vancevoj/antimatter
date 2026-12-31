package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Buttons of Video Settings: another picture, the same button. */
@Mixin(AbstractButton.class)
abstract class GlowButtonMixin {
    @Inject(method = "renderWidget", at = @At("HEAD"), cancellable = true)
    private void antimatter$glow(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (GlowUi.button((AbstractWidget) (Object) this, g)) ci.cancel();
    }
}
