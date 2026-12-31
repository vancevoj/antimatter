package ee.vance.antimatter.mixin.simstats;

import ee.vance.antimatter.sim.ChunkTick;
import net.minecraft.server.level.ServerChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.stats: time spent in the chunk tick loop (random ticks, spawning bookkeeping, change broadcast). */
@Mixin(ServerChunkCache.class)
public abstract class ChunkPhaseMixin {
    @Inject(method = "tickChunks", at = @At("HEAD"))
    private void am$start(CallbackInfo ci) {
        ChunkTick.chunkPhaseStart();
    }

    @Inject(method = "tickChunks", at = @At("RETURN"))
    private void am$end(CallbackInfo ci) {
        ChunkTick.chunkPhaseEnd();
    }
}
