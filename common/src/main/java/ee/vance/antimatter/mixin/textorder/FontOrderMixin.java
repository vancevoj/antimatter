package ee.vance.antimatter.mixin.textorder;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.fx.VisualOrder;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Component text drawn in the world (name tags) gets its kept visual order (see {@link VisualOrder}). */
@Mixin(Font.class)
public abstract class FontOrderMixin {
    @WrapOperation(method = "drawInBatch(Lnet/minecraft/network/chat/Component;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)I",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/network/chat/Component;getVisualOrderText()Lnet/minecraft/util/FormattedCharSequence;"))
    private FormattedCharSequence antimatter$order(Component text, Operation<FormattedCharSequence> original) {
        try {
            return VisualOrder.ofOperation(text, original);
        } catch (Throwable t) {
            Guard.fail(Feature.TEXT_LAYOUT, t);
            return original.call(text);
        }
    }
}
