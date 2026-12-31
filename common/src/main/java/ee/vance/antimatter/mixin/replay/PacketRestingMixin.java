package ee.vance.antimatter.mixin.replay;

import ee.vance.antimatter.modern.Resting;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The server changed a block entity, or made it do something. */
@Mixin(ClientPacketListener.class)
abstract class PacketRestingMixin {
    @Inject(method = "handleBlockEntityData", at = @At("RETURN"))
    private void antimatter$data(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        Resting.touched(packet.getPos());
    }

    @Inject(method = "handleBlockEvent", at = @At("RETURN"))
    private void antimatter$event(ClientboundBlockEventPacket packet, CallbackInfo ci) {
        Resting.touched(packet.getPos());
    }
}
