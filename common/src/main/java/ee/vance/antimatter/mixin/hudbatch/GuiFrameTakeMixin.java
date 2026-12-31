package ee.vance.antimatter.mixin.hudbatch;

import ee.vance.antimatter.modern.GuiFrame;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.StagedVertexBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** The interface's vertices are copied before they go to the graphics card, when they are to be kept. */
@Mixin(GuiRenderer.class)
abstract class GuiFrameTakeMixin {
    @Shadow @Final private List<GuiRenderer.Draw> draws;
    @Shadow @Final private StagedVertexBuffer vertexBuffer;
    @Shadow private int firstDrawIndexAfterBlur;

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/StagedVertexBuffer;upload()V"))
    private void antimatter$take(CallbackInfo ci) {
        if (!GuiFrame.taking()) return;
        vertexBuffer.finishLastVertexBuilder();
        int size = 0;
        for (GuiRenderer.Draw d : draws) {   // the places upload() will give them
            StagedVertexBuffer.Draw v = d.draw();
            if (v.isEmpty()) continue;
            v.vertexOffset = net.minecraft.util.Mth.roundToward(size, v.format.getVertexSize());
            size = v.vertexOffset + v.vertexBufferSize;
        }
        GuiFrame.take(draws, firstDrawIndexAfterBlur, size);
    }
}
