package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.Dark;
import net.minecraft.client.gui.components.toasts.TutorialToast;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Dark words on hints that are dark now; the title has its colour from the start. */
@Mixin(TutorialToast.class)
abstract class DarkHintMixin {
    @ModifyArg(method = "extractRenderState", index = 4, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V"))
    private int antimatter$light(int colour) {
        return Dark.toast(colour);
    }

    @ModifyArg(method = "<init>(Lnet/minecraft/client/gui/Font;Lnet/minecraft/client/gui/components/toasts/TutorialToast$Icons;Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/Component;ZI)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/network/chat/MutableComponent;withColor(I)Lnet/minecraft/network/chat/MutableComponent;"))
    private int antimatter$title(int colour) {
        return Dark.toast(colour);
    }
}
