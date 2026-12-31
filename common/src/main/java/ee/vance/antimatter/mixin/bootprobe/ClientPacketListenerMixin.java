package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.boot.BootClock;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    private static final String ENSURE = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V";

    @Inject(method = "handleLogin", at = @At(value = "INVOKE", target = ENSURE, shift = At.Shift.AFTER), require = 0)
    private void antimatter$login(ClientboundLoginPacket p, CallbackInfo ci) {
        BootClock.world("client.login");
    }

    @Inject(method = "handleLevelChunkWithLight", at = @At(value = "INVOKE", target = ENSURE, shift = At.Shift.AFTER), require = 0)
    private void antimatter$chunk(ClientboundLevelChunkWithLightPacket p, CallbackInfo ci) {
        BootClock.world("client.firstChunk");
    }

    @Inject(method = "handleGameEvent", at = @At(value = "INVOKE", target = ENSURE, shift = At.Shift.AFTER), require = 0)
    private void antimatter$event(ClientboundGameEventPacket p, CallbackInfo ci) {
        if (p.getEvent() == ClientboundGameEventPacket.LEVEL_CHUNKS_LOAD_START) {
            BootClock.world("client.chunksStart");
        }
    }
}
