package ee.vance.antimatter.mixin.wholeview;

import ee.vance.antimatter.frame.WholeView;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** terrain.wholeView, see {@link WholeView}. */
@Mixin(LevelRenderer.class)
abstract class OcclusionGraphWholeMixin {
    @Shadow
    public abstract void needsUpdate();

    @Inject(method = "setupRender", at = @At("HEAD"))
    private void antimatter$whole(CallbackInfo ci) {
        if (WholeView.due()) needsUpdate();
    }
}
