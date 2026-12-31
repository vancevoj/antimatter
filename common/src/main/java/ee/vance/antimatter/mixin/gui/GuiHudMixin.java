package ee.vance.antimatter.mixin.gui;

import ee.vance.antimatter.gui.IconAtlas;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the HUD pass: a mod that batches the whole HUD (ImmediatelyFast) owns item drawing there. */
@Mixin(Gui.class)
public abstract class GuiHudMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void antimatter$hudBegin(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        IconAtlas.inHud = true;
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void antimatter$hudEnd(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        IconAtlas.inHud = false;
    }
}
