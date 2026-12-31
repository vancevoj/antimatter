package ee.vance.antimatter.mixin.crowd;

import ee.vance.antimatter.modern.Crowd;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.feature.FeatureRendererMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The crowd's finished vertices are one more kind of thing the game can draw. */
@Mixin(FeatureRenderDispatcher.class)
public abstract class FeatureCrowdMixin {
    @Shadow @Final private FeatureRendererMap featureRenderers;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$drawer(CallbackInfo ci) {
        featureRenderers.put(Crowd.TYPE, new Crowd.Drawer());
        featureRenderers.put(Crowd.LATE, new Crowd.LateDrawer());
    }
}
