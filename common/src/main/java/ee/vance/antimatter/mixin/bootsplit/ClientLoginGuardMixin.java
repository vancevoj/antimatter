package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.Deferred;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Last line: any path into a world that slipped past the gates finishes the background load first. */
@Mixin(ClientPacketListener.class)
public abstract class ClientLoginGuardMixin {
    @Inject(method = "handleLogin", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V", shift = At.Shift.AFTER))
    private void antimatter$finish(ClientboundLoginPacket p, CallbackInfo ci) {
        Deferred.finishNow();
    }
}
