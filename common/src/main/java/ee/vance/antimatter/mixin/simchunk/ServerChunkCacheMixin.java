package ee.vance.antimatter.mixin.simchunk;

import ee.vance.antimatter.sim.ChunkAccess;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.chunkAccess: an epoch that moves whenever the chunk source's small cache changes. */
@Mixin(ServerChunkCache.class)
public abstract class ServerChunkCacheMixin implements ChunkAccess.Epoch {
    @Shadow
    @Final
    Thread mainThread;

    @Unique
    private int am$epoch;

    @Override
    public int am$epoch() {
        return this.am$epoch;
    }

    @Override
    public Thread am$mainThread() {
        return this.mainThread;
    }

    @Inject(method = "storeInCache", at = @At("HEAD"))
    private void am$store(long pos, net.minecraft.world.level.chunk.ChunkAccess chunk, ChunkStatus status, CallbackInfo ci) {
        this.am$epoch++;
    }

    @Inject(method = "clearCache", at = @At("HEAD"))
    private void am$clear(CallbackInfo ci) {
        this.am$epoch++;
    }
}
