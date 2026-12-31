package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.join.JoinProbe;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.network.protocol.configuration.ClientboundFinishConfigurationPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Join probe: the configuration phase (registries, tags, mod negotiation) on the client. */
@Mixin(ClientConfigurationPacketListenerImpl.class)
public abstract class JoinConfigProbeMixin {
    private static final String ENSURE = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V";

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void antimatter$start(CallbackInfo ci) {
        JoinProbe.mark("client.config");
    }

    @Inject(method = "handleConfigurationFinished", at = @At(value = "INVOKE", target = ENSURE, shift = At.Shift.AFTER), require = 0)
    private void antimatter$finish(ClientboundFinishConfigurationPacket p, CallbackInfo ci) {
        JoinProbe.mark("client.configDone");
    }

    @Inject(method = "handleConfigurationFinished", at = @At("RETURN"), require = 0)
    private void antimatter$finishEnd(ClientboundFinishConfigurationPacket p, CallbackInfo ci) {
        JoinProbe.mark("client.configDone.end");
    }
}
