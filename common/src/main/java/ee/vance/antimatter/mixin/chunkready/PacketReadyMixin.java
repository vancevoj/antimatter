package ee.vance.antimatter.mixin.chunkready;

import ee.vance.antimatter.modern.ReadyChunks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The network thread asks for the packet's work first and only then hands it to the render thread. */
@Mixin(ClientPacketListener.class)
abstract class PacketReadyMixin {
    @Shadow private ClientLevel level;

    @Inject(method = "handleLevelChunkWithLight", at = @At("HEAD"))
    private void antimatter$unpack(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        if (!Minecraft.getInstance().packetProcessor().isSameThread()) ReadyChunks.unpack(level, packet);
    }
}
