package ee.vance.antimatter.mixin.gui;

import ee.vance.antimatter.modern.GuiItems;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every item of the frame has its place: the moving ones are drawn. */
@Mixin(GuiRenderer.class)
abstract class GuiRendererItemsMixin {
    @Shadow @Final private FeatureRenderDispatcher featureRenderDispatcher;

    @Inject(method = "prepareItemElements", at = @At(value = "INVOKE", ordinal = 0, shift = At.Shift.AFTER, target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;forEachItem(Ljava/util/function/Consumer;)V"))
    private void antimatter$draw(CallbackInfo ci) {
        GuiItems.draw(featureRenderDispatcher);
    }
}
