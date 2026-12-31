package ee.vance.antimatter.mixin.textorder;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.GuiText;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Plain strings of the interface keep their order on screen (see {@link GuiText}). */
@Mixin(GuiGraphicsExtractor.class)
abstract class GuiOrderMixin {
    @WrapOperation(method = "text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/locale/Language;getVisualOrder(Lnet/minecraft/network/chat/FormattedText;)Lnet/minecraft/util/FormattedCharSequence;"))
    private FormattedCharSequence antimatter$order(Language language, FormattedText text, Operation<FormattedCharSequence> game, @Local(argsOnly = true) String string) {
        return GuiText.order(string, () -> game.call(language, text));
    }
}
