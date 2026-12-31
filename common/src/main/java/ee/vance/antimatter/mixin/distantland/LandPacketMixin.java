package ee.vance.antimatter.mixin.distantland;

import ee.vance.antimatter.land.LandNet;
import ee.vance.antimatter.land.LandServer;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Land from a server is taken in by the thread of the network, the game's own thread has nothing to do with it. */
@Mixin(ClientboundCustomPayloadPacket.class)
abstract class LandPacketMixin {
    @Shadow @Final private CustomPacketPayload payload;

    @Inject(method = "handle(Lnet/minecraft/network/protocol/common/ClientCommonPacketListener;)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$land(ClientCommonPacketListener listener, CallbackInfo ci) {
        if (!(payload instanceof LandNet.Payload p)) return;
        LandServer.received(p.bytes());
        ci.cancel();
    }
}
