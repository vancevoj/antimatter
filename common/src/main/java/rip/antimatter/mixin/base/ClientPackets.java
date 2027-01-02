package rip.antimatter.mixin.base;

import rip.antimatter.frame.ChunkFlow;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.INetHandler;
import net.minecraft.network.NetworkManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(NetworkManager.class)
abstract class ClientPackets {
    @Shadow private INetHandler packetListener;

    @Redirect(method="processReceivedPackets", at=@At(value="INVOKE", target="Ljava/util/Queue;isEmpty()Z", remap=false))
    private boolean am$remaining(java.util.Queue<?> packets) {
        if (!(packetListener instanceof NetHandlerPlayClient)) return packets.isEmpty();
        return ChunkFlow.pause(packets, (NetHandlerPlayClient)packetListener);
    }
}
