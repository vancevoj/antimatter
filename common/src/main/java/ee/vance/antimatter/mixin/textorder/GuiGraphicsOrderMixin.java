package ee.vance.antimatter.mixin.textorder;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.fx.VisualOrder;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** HUD component text rebuilt every frame (sidebar, boss bars, player list) gets its kept visual order too. */
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsOrderMixin {
    @WrapOperation(method = {"drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)I",
            "drawCenteredString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/network/chat/Component;getVisualOrderText()Lnet/minecraft/util/FormattedCharSequence;"))
    private FormattedCharSequence antimatter$guiOrder(Component text, Operation<FormattedCharSequence> original) {
        try {
            return VisualOrder.ofOperation(text, original);
        } catch (Throwable t) {
            Guard.fail(Feature.TEXT_LAYOUT, t);
            return original.call(text);
        }
    }
}
