package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** This client draws the text box as an outline and an inset rectangle. */
@Mixin(EditBox.class)
abstract class GlowSpritesMixin {
    @WrapOperation(method = "renderWidget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V", ordinal = 0))
    private void antimatter$outline(GuiGraphics g, int x, int y, int right, int bottom, int color, Operation<Void> draw) {
        if (!GlowUi.on()) {
            draw.call(g, x, y, right, bottom, color);
            return;
        }
        boolean selected = ((EditBox) (Object) this).isFocused();
        GlowUi.sprite(g, selected ? "widget/text_field_highlighted" : "widget/text_field", x + 1, y + 1, right - x - 2, bottom - y - 2);
    }

    @WrapOperation(method = "renderWidget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V", ordinal = 1))
    private void antimatter$inside(GuiGraphics g, int x, int y, int right, int bottom, int color, Operation<Void> draw) {
        if (!GlowUi.on()) draw.call(g, x, y, right, bottom, color);
    }
}
