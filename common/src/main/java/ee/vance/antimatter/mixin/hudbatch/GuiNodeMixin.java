package ee.vance.antimatter.mixin.hudbatch;

import ee.vance.antimatter.modern.GuiLayers;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What goes onto a layer leaves its edges there as numbers. */
@Mixin(GuiRenderState.Node.class)
abstract class GuiNodeMixin {
    @Inject(method = "addItem", at = @At("TAIL"))
    private void antimatter$item(GuiItemRenderState s, CallbackInfo ci) {
        GuiLayers.mark((GuiRenderState.Node) (Object) this, s.bounds());
    }

    @Inject(method = "addText", at = @At("TAIL"))
    private void antimatter$text(GuiTextRenderState s, CallbackInfo ci) {
        GuiLayers.mark((GuiRenderState.Node) (Object) this, s.bounds());
    }

    @Inject(method = "addPicturesInPictureState", at = @At("TAIL"))
    private void antimatter$picture(PictureInPictureRenderState s, CallbackInfo ci) {
        GuiLayers.mark((GuiRenderState.Node) (Object) this, s.bounds());
    }

    @Inject(method = "addGuiElement", at = @At("TAIL"))
    private void antimatter$element(GuiElementRenderState s, CallbackInfo ci) {
        GuiLayers.mark((GuiRenderState.Node) (Object) this, s.bounds());
    }
}
