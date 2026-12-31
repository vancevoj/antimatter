package ee.vance.antimatter.mixin.wholeview;

import ee.vance.antimatter.frame.WholeView;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** terrain.wholeView, see {@link WholeView}. */
@Mixin(SectionOcclusionGraph.class)
abstract class OcclusionGraphWholeMixin {
    @Shadow
    public abstract void invalidate();

    @Inject(method = "update", at = @At("HEAD"))
    private void antimatter$whole(CallbackInfo ci) {
        if (WholeView.due()) invalidate();
    }
}
