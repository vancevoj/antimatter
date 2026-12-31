package ee.vance.antimatter.mixin.joinmesh;

import ee.vance.antimatter.join.JoinFirstView;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** First view begins whenever vanilla starts waiting for a new level (join, respawn, dimension change). */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerFirstViewMixin {
    @Inject(method = "startWaitingForNewLevel(Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/client/multiplayer/ClientLevel;Lnet/minecraft/client/gui/screens/ReceivingLevelScreen$Reason;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceKey;)V", at = @At("HEAD"))
    private void antimatter$begin(CallbackInfo ci) {
        JoinFirstView.begin();
    }
}
