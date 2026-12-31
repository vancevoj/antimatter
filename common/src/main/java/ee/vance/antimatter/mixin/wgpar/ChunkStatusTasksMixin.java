package ee.vance.antimatter.mixin.wgpar;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.worldgen.ParallelSteps;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import org.spongepowered.asm.mixin.Mixin;

import java.util.concurrent.CompletableFuture;

/** Structure starts, surface and carvers leave the single worldgen mailbox, the way vanilla's noise step does (see ParallelSteps). */
@Mixin(ChunkStatusTasks.class)
public abstract class ChunkStatusTasksMixin {
    @WrapMethod(method = "generateSurface")
    private static CompletableFuture<ChunkAccess> antimatter$surface(WorldGenContext ctx, ChunkStep step,
                                                                    StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk,
                                                                    Operation<CompletableFuture<ChunkAccess>> op) {
        if (!ParallelSteps.active()) {
            return op.call(ctx, step, cache, chunk);
        }
        return ParallelSteps.offload(() -> op.call(ctx, step, cache, chunk), ParallelSteps.Step.SURFACE);
    }

    @WrapMethod(method = "generateCarvers")
    private static CompletableFuture<ChunkAccess> antimatter$carvers(WorldGenContext ctx, ChunkStep step,
                                                                    StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk,
                                                                    Operation<CompletableFuture<ChunkAccess>> op) {
        if (!ParallelSteps.active()) {
            return op.call(ctx, step, cache, chunk);
        }
        return ParallelSteps.offload(() -> op.call(ctx, step, cache, chunk), ParallelSteps.Step.CARVERS);
    }

    @WrapMethod(method = "generateStructureStarts")
    private static CompletableFuture<ChunkAccess> antimatter$starts(WorldGenContext ctx, ChunkStep step,
                                                                  StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk,
                                                                  Operation<CompletableFuture<ChunkAccess>> op) {
        if (!ParallelSteps.startsActive()) {
            return op.call(ctx, step, cache, chunk);
        }
        return ParallelSteps.offload(() -> op.call(ctx, step, cache, chunk), ParallelSteps.Step.STARTS);
    }
}
