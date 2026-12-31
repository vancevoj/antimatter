package ee.vance.antimatter.mixin.chunkready;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.ReadyChunks;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientChunkCache.class)
abstract class ClientChunksReadyMixin {
    @WrapOperation(method = "replaceWithPacketData", at = @At(value = "NEW", target = "(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/ChunkPos;)Lnet/minecraft/world/level/chunk/LevelChunk;"))
    private LevelChunk antimatter$ready(Level level, ChunkPos pos, Operation<LevelChunk> original, @Local(argsOnly = true) ClientboundLevelChunkPacketData data) {
        LevelChunk ready = ReadyChunks.take(data, level, pos);
        return ready != null ? ready : original.call(level, pos);
    }

    @Inject(method = "replaceWithPacketData", at = @At("RETURN"))
    private void antimatter$done(int x, int z, ClientboundLevelChunkPacketData data, CallbackInfoReturnable<LevelChunk> cir) {
        ReadyChunks.done(data);
    }
}
