package ee.vance.antimatter.mixin.textorder;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.fx.VisualOrder;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A name built anew every frame with the same words gets the same sequence of characters (see {@link VisualOrder}). */
@Mixin(MutableComponent.class)
abstract class ComponentOrderMixin {
    @WrapOperation(method = "getVisualOrderText", at = @At(value = "INVOKE", target = "Lnet/minecraft/locale/Language;getVisualOrder(Lnet/minecraft/network/chat/FormattedText;)Lnet/minecraft/util/FormattedCharSequence;"))
    private FormattedCharSequence antimatter$order(Language language, FormattedText text, Operation<FormattedCharSequence> game) {
        return VisualOrder.kept(language, (MutableComponent) (Object) this, () -> game.call(language, text));
    }
}
