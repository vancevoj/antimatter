package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.join.JoinProbe;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Join probe: render thread time spent decoding chunk packets during a level timeline. */
@Mixin(ClientPacketListener.class)
public abstract class JoinCostProbeMixin {
    private static final String ENSURE = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V";

    @Inject(method = "handleLevelChunkWithLight", at = @At(value = "INVOKE", target = ENSURE, shift = At.Shift.AFTER), require = 0)
    private void antimatter$begin(ClientboundLevelChunkWithLightPacket p, CallbackInfo ci) {
        JoinProbe.costBegin();
    }

    @Inject(method = "handleLevelChunkWithLight", at = @At("RETURN"), require = 0)
    private void antimatter$end(ClientboundLevelChunkWithLightPacket p, CallbackInfo ci) {
        JoinProbe.costEnd(0);
    }
}
