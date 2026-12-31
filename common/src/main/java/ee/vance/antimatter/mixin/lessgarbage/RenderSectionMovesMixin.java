package ee.vance.antimatter.mixin.lessgarbage;

import ee.vance.antimatter.frame.ViewMoves;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** frame.lessGarbage: counts section moves, so the view area knows whether its sections are where it left them. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class RenderSectionMovesMixin {
    @Inject(method = "setOrigin", at = @At("HEAD"))
    private void antimatter$counted(int x, int y, int z, CallbackInfo ci) {
        ViewMoves.moves++;
    }
}
