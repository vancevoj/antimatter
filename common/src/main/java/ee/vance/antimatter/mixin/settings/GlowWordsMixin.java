package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The words of an explanation, to put a line before them. */
@Mixin(Tooltip.class)
abstract class GlowWordsMixin implements GlowUi.Words {
    @Shadow @Final private Component message;

    @Override
    public Component antimatter$words() {
        return message;
    }

    /** Longer lines on these screens: the explanations of some settings would not fit above or below their button otherwise. */
    @ModifyExpressionValue(method = "splitTooltip", at = @At(value = "CONSTANT", args = "intValue=170"))
    private static int antimatter$wide(int width) {
        return GlowUi.on() ? 250 : width;
    }
}
