package ee.vance.antimatter.mixin.simticks;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.sim.ChunkTick;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** sim.chunkTick: tickChunks walks only the holders whose ticking chunk is set, kept between changes. */
@Mixin(ServerChunkCache.class)
public abstract class ServerChunkCacheTickMixin {
    @WrapOperation(method = "tickChunks", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ChunkMap;getChunks()Ljava/lang/Iterable;"))
    private Iterable<ChunkHolder> am$ticking(ChunkMap map, Operation<Iterable<ChunkHolder>> op) {
        if (ChunkTick.ready()) {
            try {
                return ChunkTick.tickingHolders((ChunkTick.MapAccess) map);
            } catch (Throwable t) {
                Guard.fail(Feature.SIM_CHUNK_TICK, t);
            }
        }
        return op.call(map);
    }
}
