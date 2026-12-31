package ee.vance.antimatter.mixin.wgfeat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.worldgen.RegionGate;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import org.spongepowered.asm.mixin.Mixin;

import java.util.concurrent.CompletableFuture;

/** The features step leaves the single worldgen queue through {@link RegionGate}; light init and spawn take claims. */
@Mixin(ChunkStatusTasks.class)
public abstract class FeatureStepMixin {
    private static final long[] NO_STARTS = new long[0];

    @WrapMethod(method = "generateFeatures")
    private static CompletableFuture<ChunkAccess> antimatter$features(WorldGenContext ctx, ChunkStep step,
                                                                     StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk,
                                                                     Operation<CompletableFuture<ChunkAccess>> op) {
        long[] chunks;
        long[] reads;
        long[] starts;
        boolean pooled;
        try {
            pooled = RegionGate.active();
            if (!pooled && !RegionGate.busy()) {
                return op.call(ctx, step, cache, chunk);
            }
            chunks = RegionGate.around(chunk.getPos());
            reads = RegionGate.around(chunk.getPos(), RegionGate.READ_RADIUS);
            starts = RegionGate.starts(chunk);
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_FEATURES, t);
            if (RegionGate.busy()) {
                // Steps may still be running: wait our turn behind all of them (claims on the whole area).
                return RegionGate.run(RegionGate.Kind.FEATURES, chunk.getPos().toLong(), RegionGate.around(chunk.getPos()), RegionGate.around(chunk.getPos(), RegionGate.READ_RADIUS), NO_STARTS, false, () -> op.call(ctx, step, cache, chunk));
            }
            return op.call(ctx, step, cache, chunk);
        }
        return RegionGate.run(RegionGate.Kind.FEATURES, chunk.getPos().toLong(), chunks, reads, starts, pooled, () -> op.call(ctx, step, cache, chunk));
    }

    @WrapMethod(method = "initializeLight")
    private static CompletableFuture<ChunkAccess> antimatter$lightInit(WorldGenContext ctx, ChunkStep step,
                                                                      StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk,
                                                                      Operation<CompletableFuture<ChunkAccess>> op) {
        if (!RegionGate.active() && !RegionGate.busy()) {
            return op.call(ctx, step, cache, chunk);
        }
        return RegionGate.run(RegionGate.Kind.LIGHT_INIT, chunk.getPos().toLong(), new long[] {chunk.getPos().toLong()}, NO_STARTS, NO_STARTS, false, () -> op.call(ctx, step, cache, chunk));
    }

    @WrapMethod(method = "generateSpawn")
    private static CompletableFuture<ChunkAccess> antimatter$spawn(WorldGenContext ctx, ChunkStep step,
                                                                  StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk,
                                                                  Operation<CompletableFuture<ChunkAccess>> op) {
        if (!RegionGate.active() && !RegionGate.busy()) {
            return op.call(ctx, step, cache, chunk);
        }
        return RegionGate.run(RegionGate.Kind.SPAWN, chunk.getPos().toLong(), new long[] {chunk.getPos().toLong()}, RegionGate.around(chunk.getPos()), NO_STARTS, false, () -> op.call(ctx, step, cache, chunk));
    }
}
