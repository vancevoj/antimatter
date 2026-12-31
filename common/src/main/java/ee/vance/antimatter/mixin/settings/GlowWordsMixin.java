package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** The words of an explanation, to put a line before them. */
@Mixin(Tooltip.class)
abstract class GlowWordsMixin implements GlowUi.Words {
    @Shadow @Final private Component title;
    @Shadow @Final private List<Component> messages;

    @Override
    public Component antimatter$words() {
        if (title == null && messages.size() == 1) return messages.getFirst();
        var all = Component.empty();
        if (title != null) all.append(title);
        for (Component line : messages) {
            if (!all.getSiblings().isEmpty()) all.append("\n");
            all.append(line);
        }
        return all;
    }

    /** Longer lines on these screens: the explanations of some settings would not fit above or below their button otherwise. */
    @ModifyExpressionValue(method = "splitTooltip", at = @At(value = "CONSTANT", args = "intValue=170"))
    private static int antimatter$wide(int width) {
        return GlowUi.on() ? 250 : width;
    }
}
