package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The frame of an explanation in Video Settings. */
@Mixin(TooltipRenderUtil.class)
abstract class GlowPanelMixin {
    @Inject(method = "extractTooltipBackground", at = @At("HEAD"), cancellable = true)
    private static void antimatter$panel(GuiGraphicsExtractor g, int x, int y, int width, int height, Identifier style, CallbackInfo ci) {
        if (!GlowUi.on()) return;
        GlowUi.panel(g, x, y, width, height);
        ci.cancel();
    }
}
