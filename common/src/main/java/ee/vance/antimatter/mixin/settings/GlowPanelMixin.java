package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The frame of an explanation in Video Settings. */
@Mixin(TooltipRenderUtil.class)
abstract class GlowPanelMixin {
    @Inject(method = "renderTooltipBackground(Lnet/minecraft/client/gui/GuiGraphics;IIIII)V", at = @At("HEAD"), cancellable = true)
    private static void antimatter$panel(GuiGraphics g, int x, int y, int width, int height, int z, CallbackInfo ci) {
        if (!GlowUi.on()) return;
        GlowUi.panel(g, x, y, width, height, z);
        ci.cancel();
    }

    /** NeoForge calls its own version, which knows the colours other mods ask for. */
    @Inject(method = "renderTooltipBackground(Lnet/minecraft/client/gui/GuiGraphics;IIIIIIIII)V", at = @At("HEAD"), cancellable = true, require = 0, expect = 0, remap = false)
    private static void antimatter$panelNeo(GuiGraphics g, int x, int y, int width, int height, int z, int top, int bottom, int edgeTop, int edgeBottom, CallbackInfo ci) {
        if (!GlowUi.on()) return;
        GlowUi.panel(g, x, y, width, height, z);
        ci.cancel();
    }
}
