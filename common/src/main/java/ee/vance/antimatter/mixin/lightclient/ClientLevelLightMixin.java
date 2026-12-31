package ee.vance.antimatter.mixin.lightclient;

import ee.vance.antimatter.light.ClientLight;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Light data from the server is compared with and queued onto the client's light: a batch in flight lands first. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelLightMixin {
    @Shadow @org.spongepowered.asm.mixin.Final private java.util.Deque<Runnable> lightUpdateQueue;

    @Inject(method = "pollLightUpdates", at = @At("HEAD"), cancellable = true)
    private void antimatter$poll(CallbackInfo ci) {
        if (ClientLight.inFlight() && !this.lightUpdateQueue.isEmpty()) {
            if (this.lightUpdateQueue.size() < 1000 && ClientLight.busy()) ci.cancel(); // later, in the same order
            else ClientLight.await();
        }
    }
}
