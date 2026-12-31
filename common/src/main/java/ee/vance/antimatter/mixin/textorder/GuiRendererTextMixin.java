package ee.vance.antimatter.mixin.textorder;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.GuiText;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Texts go out as finished vertices, one element for all letters of a sheet instead of one per letter. */
@Mixin(GuiRenderer.class)
abstract class GuiRendererTextMixin {
    @Shadow @Final private GuiRenderState renderState;

    @Inject(method = "prepareText", at = @At("HEAD"), cancellable = true)
    private void antimatter$elements(CallbackInfo ci) {
        if (!Feature.TEXT_LAYOUT.on()) return;
        GuiText.elements(renderState);
        ci.cancel();
    }
}
