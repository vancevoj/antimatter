package ee.vance.antimatter.mixin.drc;

import ee.vance.antimatter.drc.Layering;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The two vanilla HUD draws whose blending is not a plain layer get exact special handling (see Layering). */
@Mixin(Gui.class)
abstract class GuiDrcMixin {
    @Inject(method = "renderVignette", at = @At("HEAD"))
    private void antimatter$drcVignetteHead(GuiGraphics g, Entity e, CallbackInfo ci) {
        Layering.setSpecial(Layering.SPECIAL_VIGNETTE);
    }

    @Inject(method = "renderVignette", at = @At("RETURN"))
    private void antimatter$drcVignetteTail(GuiGraphics g, Entity e, CallbackInfo ci) {
        Layering.setSpecial(Layering.SPECIAL_NONE);
    }

    @Inject(method = "renderCrosshair", at = @At("HEAD"))
    private void antimatter$drcCrosshairHead(GuiGraphics g, DeltaTracker d, CallbackInfo ci) {
        Layering.setSpecial(Layering.SPECIAL_CROSSHAIR);
    }

    @Inject(method = "renderCrosshair", at = @At("RETURN"))
    private void antimatter$drcCrosshairTail(GuiGraphics g, DeltaTracker d, CallbackInfo ci) {
        Layering.setSpecial(Layering.SPECIAL_NONE);
    }
}
