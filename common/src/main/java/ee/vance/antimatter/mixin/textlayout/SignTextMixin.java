package ee.vance.antimatter.mixin.textlayout;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.modern.TextCache;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.AbstractSignRenderer;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The width of a sign's line is counted once, and empty lines (every sign has eight lines) are not handed on. */
@Mixin(AbstractSignRenderer.class)
abstract class SignTextMixin {
    @WrapOperation(method = "submitSignText", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Font;width(Lnet/minecraft/util/FormattedCharSequence;)I"))
    private int antimatter$width(Font font, FormattedCharSequence line, Operation<Integer> game) {
        return TextCache.on() ? TextCache.width(font, line) : game.call(font, line);
    }

    @WrapWithCondition(method = "submitSignText", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitText(Lcom/mojang/blaze3d/vertex/PoseStack;FFLnet/minecraft/util/FormattedCharSequence;ZLnet/minecraft/client/gui/Font$DisplayMode;IIII)V"))
    private boolean antimatter$something(SubmitNodeCollector to, PoseStack poses, float x, float y, FormattedCharSequence line, boolean shadow, Font.DisplayMode mode, int light, int color, int back, int outline) {
        return line != FormattedCharSequence.EMPTY || !TextCache.on();
    }
}
