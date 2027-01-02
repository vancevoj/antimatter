package rip.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import rip.antimatter.client.GlowUi;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Buttons of Video Settings: another picture, the same button. */
@Mixin(AbstractButton.class)
abstract class GlowButtonMixin {
    @WrapWithCondition(method = "renderWidget", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/AbstractButton;renderContents(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    private boolean antimatter$glow(AbstractButton button, GuiGraphics g, int x, int y, float delta) {
        return !GlowUi.whole(button) || !GlowUi.button(button, g);
    }

    /** Buttons with a symbol of their own only get another plate. */
    @Inject(method = "renderDefaultSprite", at = @At("HEAD"), cancellable = true)
    private void antimatter$plate(GuiGraphics g, CallbackInfo ci) {
        if (GlowUi.plate((AbstractButton) (Object) this, g)) ci.cancel();
    }

    /** Their words are the game's, in the color of the menus. */
    @ModifyArg(method = "renderDefaultLabel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/AbstractButton;renderScrollingStringOverContents(Lnet/minecraft/client/gui/ActiveTextCollector;Lnet/minecraft/network/chat/Component;I)V"), index = 1)
    private Component antimatter$words(Component words) {
        return GlowUi.words(words);
    }
}
