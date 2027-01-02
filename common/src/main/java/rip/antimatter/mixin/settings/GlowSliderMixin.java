package rip.antimatter.mixin.settings;

import rip.antimatter.client.GlowUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sliders of Video Settings: another picture, the same slider. */
@Mixin(AbstractSliderButton.class)
abstract class GlowSliderMixin {
    @Shadow protected double value;

    @Shadow protected abstract void handleCursor(GuiGraphicsExtractor g);

    @Inject(method = "extractWidgetRenderState", at = @At("HEAD"), cancellable = true)
    private void antimatter$glow(GuiGraphicsExtractor g, int x, int y, float delta, CallbackInfo ci) {
        if (!GlowUi.slider((AbstractWidget) (Object) this, g, value)) return;
        handleCursor(g);
        ci.cancel();
    }
}
