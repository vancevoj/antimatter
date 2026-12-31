package ee.vance.antimatter.mixin.lightclient;

import ee.vance.antimatter.light.ClientLight;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Section remeshes wait while light work for the client is pending, so new blocks show with their light. */
@Mixin(net.minecraft.client.renderer.extract.LevelExtractor.class)
public abstract class LevelRendererLightMixin {
    @Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$hold(int x, int y, int z, boolean reRenderOnMainThread, CallbackInfo ci) {
        if (ClientLight.hold(x, y, z, reRenderOnMainThread)) {
            ci.cancel();
        } else if (ee.vance.antimatter.core.Feature.LIGHT_PROBE.on()) {
            ClientLight.countMark(); // counters only: marks that reach the renderer
        }
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void antimatter$leave(net.minecraft.client.multiplayer.ClientLevel level, CallbackInfo ci) {
        if (level == null) {
            ClientLight.leave();
        }
    }
}
