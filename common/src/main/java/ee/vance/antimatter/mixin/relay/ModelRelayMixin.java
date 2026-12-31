package ee.vance.antimatter.mixin.relay;

import ee.vance.antimatter.modern.Relay;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A model another core has written already is only put into its place. */
@Mixin(ModelFeatureRenderer.class)
abstract class ModelRelayMixin {
    @Inject(method = "prepareModel", at = @At("HEAD"), cancellable = true)
    private void antimatter$written(ModelFeatureRenderer.Submit<?> submit, CallbackInfo ci) {
        if (Relay.give(submit, (ModelFeatureRenderer) (Object) this)) ci.cancel();
    }
}
