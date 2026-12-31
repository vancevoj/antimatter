package ee.vance.antimatter.mixin.lessgarbage;

import ee.vance.antimatter.frame.VisibleSections;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** frame.lessGarbage: a refill of the visible list with the same sections keeps its stamp (see {@link VisibleSections}). */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererRefillMixin {
    @Shadow
    @Final
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;

    @Inject(method = {"allChanged", "setLevel"}, at = @At("HEAD"))
    private void antimatter$refillCleared(CallbackInfo ci) {
        VisibleSections.cleared();
    }

    @Inject(method = "applyFrustum", at = @At("HEAD"))
    private void antimatter$refillHead(CallbackInfo ci) {
        VisibleSections.refillHead(visibleSections);
    }

    @Inject(method = "applyFrustum", at = @At("RETURN"))
    private void antimatter$refillDone(CallbackInfo ci) {
        VisibleSections.refillDone(visibleSections);
    }
}
