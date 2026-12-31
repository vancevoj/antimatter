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
import org.spongepowered.asm.mixin.Unique;

import java.util.concurrent.CompletableFuture;

/** The features step leaves its dimension's worldgen queue through {@link RegionGate}; light init and spawn take claims. */
@Mixin(ChunkStatusTasks.class)
public abstract class FeatureStepMixin {
    @Unique private static final long[] antimatter$NONE = new long[0];

    @WrapMethod(method = "generateFeatures")
    private static CompletableFuture<ChunkAccess> antimatter$features(WorldGenContext ctx, ChunkStep step,
                                                                     StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk,
                                                                     Operation<CompletableFuture<ChunkAccess>> op) {
        RegionGate gate = RegionGate.of(ctx.level());
        boolean pooled = RegionGate.active();
        if (!pooled && !gate.busy()) {
            return op.call(ctx, step, cache, chunk);
        }
        long[] starts;
        try {
            starts = RegionGate.starts(chunk);
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_FEATURES, t);   // the claims on the chunks hold, the open steps still get done in order
            starts = antimatter$NONE;
            pooled = false;
        }
        return gate.run(RegionGate.Kind.FEATURES, chunk.getPos().pack(), RegionGate.around(chunk.getPos()), gate.beyond(chunk.getPos()), starts, pooled, () -> op.call(ctx, step, cache, chunk));
    }

    @WrapMethod(method = "initializeLight")
    private static CompletableFuture<ChunkAccess> antimatter$lightInit(WorldGenContext ctx, ChunkStep step,
                                                                      StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk,
                                                                      Operation<CompletableFuture<ChunkAccess>> op) {
        RegionGate gate = RegionGate.of(ctx.level());
        if (!gate.busy()) {
            return op.call(ctx, step, cache, chunk);
        }
        long pos = chunk.getPos().pack();
        return gate.run(RegionGate.Kind.LIGHT_INIT, pos, new long[] {pos}, antimatter$NONE, antimatter$NONE, false, () -> op.call(ctx, step, cache, chunk));
    }

    @WrapMethod(method = "generateSpawn")
    private static CompletableFuture<ChunkAccess> antimatter$spawn(WorldGenContext ctx, ChunkStep step,
                                                                  StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk,
                                                                  Operation<CompletableFuture<ChunkAccess>> op) {
        RegionGate gate = RegionGate.of(ctx.level());
        if (!gate.busy()) {
            return op.call(ctx, step, cache, chunk);
        }
        return gate.run(RegionGate.Kind.SPAWN, chunk.getPos().pack(), new long[] {chunk.getPos().pack()}, RegionGate.beside(chunk.getPos()), antimatter$NONE, false, () -> op.call(ctx, step, cache, chunk));
    }
}
