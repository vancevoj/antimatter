package rip.antimatter.mixin.hudbatch;

import rip.antimatter.modern.GuiLayers;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.gui.render.state.GuiItemRenderState;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.gui.render.state.GuiTextRenderState;
import net.minecraft.client.gui.render.state.pip.PictureInPictureRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What goes onto a layer leaves its edges there as numbers. */
@Mixin(GuiRenderState.Node.class)
abstract class GuiNodeMixin {
    @Inject(method = "submitItem", at = @At("TAIL"))
    private void antimatter$item(GuiItemRenderState s, CallbackInfo ci) {
        GuiLayers.mark((GuiRenderState.Node) (Object) this, s.bounds());
    }

    @Inject(method = "submitText", at = @At("TAIL"))
    private void antimatter$text(GuiTextRenderState s, CallbackInfo ci) {
        GuiLayers.mark((GuiRenderState.Node) (Object) this, s.bounds());
    }

    @Inject(method = "submitPicturesInPictureState", at = @At("TAIL"))
    private void antimatter$picture(PictureInPictureRenderState s, CallbackInfo ci) {
        GuiLayers.mark((GuiRenderState.Node) (Object) this, s.bounds());
    }

    @Inject(method = "submitGuiElement", at = @At("TAIL"))
    private void antimatter$element(GuiElementRenderState s, CallbackInfo ci) {
        GuiLayers.mark((GuiRenderState.Node) (Object) this, s.bounds());
    }
}
