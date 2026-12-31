package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.Dark;
import net.minecraft.client.gui.components.toasts.RecipeToast;
import net.minecraft.client.gui.components.toasts.TutorialToast;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Dark words on messages that are dark now. */
@Mixin({RecipeToast.class, TutorialToast.class})
abstract class DarkToastMixin {
    @ModifyArg(method = "render", index = 4, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)I"))
    private int antimatter$light(int colour) {
        return Dark.toast(colour);
    }
}
