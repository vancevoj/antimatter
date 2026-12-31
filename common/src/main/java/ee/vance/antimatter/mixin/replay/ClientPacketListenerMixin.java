package ee.vance.antimatter.mixin.replay;

import ee.vance.antimatter.replay.Replay;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Exact triggers from the network: block entity data (covers mods that override onDataPacket without calling load)
 * and block events (chest and shulker lids, bells, note blocks). TAIL runs only on the main thread pass.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(require = 0, method = "handleBlockEntityData", at = @At("TAIL"))
    private void antimatter$beData(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        Replay.onPosChanged(packet.getPos());
    }

    @Inject(require = 0, method = "handleBlockEvent", at = @At("TAIL"))
    private void antimatter$blockEvent(ClientboundBlockEventPacket packet, CallbackInfo ci) {
        Replay.onPosChanged(packet.getPos());
    }
}
