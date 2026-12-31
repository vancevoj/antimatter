package ee.vance.antimatter.mixin.lightclient;

import ee.vance.antimatter.light.ClientLight;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The client's light engine (light.engine.client): the frame's light call runs within a budget and hands the rest to
 * the light worker; every change to the engine first waits for a batch in flight. Other engines (the server's) are
 * untouched: the checks below only act on the registered client engine.
 */
@Mixin(LevelLightEngine.class)
public abstract class LevelLightClientMixin {
    @Inject(method = "runLightUpdates", at = @At("HEAD"), cancellable = true)
    private void antimatter$run(CallbackInfoReturnable<Integer> cir) {
        if (ClientLight.isClient((LevelLightEngine) (Object) this) && !ClientLight.onWorker()) {
            int n = ClientLight.run((LevelLightEngine) (Object) this);
            if (n >= 0) {
                cir.setReturnValue(n);
            }
        }
    }

    @Inject(method = "hasLightWork", at = @At("HEAD"), cancellable = true)
    private void antimatter$hasWork(CallbackInfoReturnable<Boolean> cir) {
        if (ClientLight.isClient((LevelLightEngine) (Object) this) && ClientLight.inFlight() && !ClientLight.onWorker()) {
            cir.setReturnValue(true); // a batch on the worker: work, without reading the engine it is changing
        }
    }

    @Inject(method = {"checkBlock", "updateSectionStatus", "setLightEnabled", "queueSectionData", "retainData",
            "propagateLightSources"}, at = @At("HEAD"))
    private void antimatter$change(CallbackInfo ci) {
        if (ClientLight.isClient((LevelLightEngine) (Object) this)) {
            ClientLight.await();
        }
    }
}
