package ee.vance.antimatter.mixin.hudbatch;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.modern.GuiFrame;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Comparator;
import java.util.List;

/** An interface that did not change is drawn from the buffer of the frame before (see {@link GuiFrame}). */
@Mixin(GuiRenderer.class)
abstract class GuiFrameMixin {
    @Shadow @Final private List<GuiRenderer.Draw> draws;

    @WrapOperation(method = "prepare", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;sortElements(Ljava/util/Comparator;)V"))
    private void antimatter$sort(GuiRenderState state, Comparator<GuiElementRenderState> order, Operation<Void> game) {
        if (!GuiFrame.begin(state)) game.call(state, order);
    }

    @WrapOperation(method = "prepare", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;addElementsToMeshes(Lnet/minecraft/client/renderer/state/gui/GuiRenderState$TraverseRange;)V"))
    private void antimatter$write(GuiRenderer self, GuiRenderState.TraverseRange range, Operation<Void> game) {
        if (GuiFrame.drawing()) GuiFrame.draws(draws, range == GuiRenderState.TraverseRange.AFTER_BLUR);
        else game.call(self, range);
    }

    @WrapOperation(method = "executeDraw", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/StagedVertexBuffer;getExecuteInfo(Lnet/minecraft/client/renderer/StagedVertexBuffer$Draw;)Lnet/minecraft/client/renderer/StagedVertexBuffer$ExecuteInfo;"))
    private StagedVertexBuffer.ExecuteInfo antimatter$place(StagedVertexBuffer buffer, StagedVertexBuffer.Draw draw, Operation<StagedVertexBuffer.ExecuteInfo> game) {
        StagedVertexBuffer.ExecuteInfo i = GuiFrame.place(draw);
        return i != null ? i : game.call(buffer, draw);
    }

    @Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/client/gui/render/GuiRenderer;draw()V"))
    private void antimatter$end(CallbackInfo ci) {
        GuiFrame.end();
    }
}
