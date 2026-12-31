package ee.vance.antimatter.mixin.textorder;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.modern.GuiText;
import net.minecraft.client.gui.Font;
import org.spongepowered.asm.mixin.Mixin;

/** A string is measured once. */
@Mixin(Font.class)
abstract class FontWidthMixin {
    @WrapMethod(method = "width(Ljava/lang/String;)I")
    private int antimatter$width(String text, Operation<Integer> game) {
        int w = GuiText.width((Font) (Object) this, text);
        if (w >= 0) return w;
        w = game.call(text);
        GuiText.measured((Font) (Object) this, text, w);
        return w;
    }
}
