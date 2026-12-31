package ee.vance.antimatter.mixin.hudbatch;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.GuiLayers;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The layer of a piece of the interface is found by numbers (see {@link GuiLayers}). */
@Mixin(GuiRenderState.class)
abstract class GuiLayersMixin {
    @WrapMethod(method = "navigateToAboveHighestElementWithIntersectingBounds")
    private void antimatter$navigate(ScreenRectangle bounds, Operation<Void> game) {
        if (Feature.HUD_BATCH.on()) GuiLayers.navigate((GuiRenderState) (Object) this, bounds, () -> game.call(bounds));
        else game.call(bounds);
    }

    @Inject(method = "reset", at = @At("HEAD"))
    private void antimatter$done(CallbackInfo ci) {
        GuiLayers.done((GuiRenderState) (Object) this);
    }
}
