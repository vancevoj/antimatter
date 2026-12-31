package ee.vance.antimatter.mixin.lane;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.lane.Lane;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A section built at once may send its own land from the drawing thread too. */
@Mixin(targets = {"net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection", "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$CompileTask", "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$ResortTransparencyTask"})
public abstract class SectionLaneMixin {
    @ModifyExpressionValue(method = "*", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;isOnRenderThread()Z"))
    private boolean antimatter$drawing(boolean own) {
        return own || Lane.here();
    }
}
