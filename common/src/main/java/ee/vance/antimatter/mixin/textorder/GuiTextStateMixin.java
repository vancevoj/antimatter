package ee.vance.antimatter.mixin.textorder;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.modern.GuiText;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A text at the same place in the same colour keeps its layout. */
@Mixin(GuiTextRenderState.class)
abstract class GuiTextStateMixin {
    @WrapOperation(method = "ensurePrepared", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Font;prepareText(Lnet/minecraft/util/FormattedCharSequence;FFIZZI)Lnet/minecraft/client/gui/Font$PreparedText;"))
    private Font.PreparedText antimatter$kept(Font font, FormattedCharSequence text, float x, float y, int color, boolean shadow, boolean empty, int background, Operation<Font.PreparedText> game) {
        return GuiText.prepare(font, text, x, y, color, shadow, empty, background, game);
    }
}
