package ee.vance.antimatter.mixin.hudbatch;

import ee.vance.antimatter.hud.SpriteBatch;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The HUD pass bounds the sprite batch: on at the start, drawn and off at the end. */
@Mixin(Gui.class)
public abstract class GuiBatchMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void antimatter$batchBegin(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        SpriteBatch.flush();
        SpriteBatch.inHud = true;
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void antimatter$batchEnd(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        SpriteBatch.endHud();
    }
}
