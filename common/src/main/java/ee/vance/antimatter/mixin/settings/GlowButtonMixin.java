package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Buttons of Video Settings: another picture, the same button. */
@Mixin(AbstractButton.class)
abstract class GlowButtonMixin {
    @WrapWithCondition(method = "extractWidgetRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/AbstractButton;extractContents(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
    private boolean antimatter$glow(AbstractButton button, GuiGraphicsExtractor g) {
        return !GlowUi.whole(button) || !GlowUi.button(button, g);
    }

    /** Buttons with a symbol of their own only get another plate. */
    @Inject(method = "extractDefaultSprite", at = @At("HEAD"), cancellable = true)
    private void antimatter$plate(GuiGraphicsExtractor g, CallbackInfo ci) {
        if (GlowUi.plate((AbstractButton) (Object) this, g)) ci.cancel();
    }
}
