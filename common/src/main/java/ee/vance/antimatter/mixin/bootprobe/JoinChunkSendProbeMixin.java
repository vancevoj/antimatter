package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.join.JoinMarks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Join probe: when the server sends the first chunk and the player's own chunk. */
@Mixin(PlayerChunkSender.class)
public abstract class JoinChunkSendProbeMixin {
    @Inject(method = "sendChunk", at = @At("HEAD"), require = 0)
    private static void antimatter$send(ServerGamePacketListenerImpl l, ServerLevel level, LevelChunk chunk, CallbackInfo ci) {
        JoinMarks.serverChunkSent(chunk.getPos().toLong(), l.player.chunkPosition().equals(chunk.getPos()));
    }
}
