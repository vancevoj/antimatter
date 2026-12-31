package ee.vance.antimatter.mixin.wgfeat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.util.Either;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.worldgen.RegionGate;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Supplier;

/** The features step leaves the single worldgen queue through {@link RegionGate}; light init and spawn take claims. Every step of this version starts here. */
@Mixin(ChunkStatus.class)
public abstract class FeatureStepMixin {
    @Unique private static final long[] antimatter$none = new long[0];

    @WrapOperation(method = "generate", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/status/ChunkStatus$GenerationTask;doWork(Lnet/minecraft/world/level/chunk/status/ChunkStatus;Ljava/util/concurrent/Executor;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;Lnet/minecraft/server/level/ThreadedLevelLightEngine;Ljava/util/function/Function;Ljava/util/List;Lnet/minecraft/world/level/chunk/ChunkAccess;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> antimatter$generate(ChunkStatus.GenerationTask task, ChunkStatus status, Executor queue,
            ServerLevel level, ChunkGenerator generator, StructureTemplateManager templates, ThreadedLevelLightEngine light,
            Function<ChunkAccess, CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> full, List<ChunkAccess> around, ChunkAccess chunk,
            Operation<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> op) {
        return antimatter$gate(status, chunk, () -> op.call(task, status, queue, level, generator, templates, light, full, around, chunk));
    }

    /** A chunk from the disk can stand next to one that still gets its features, so its light init waits its turn too. */
    @WrapOperation(method = "load", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/status/ChunkStatus$LoadingTask;doWork(Lnet/minecraft/world/level/chunk/status/ChunkStatus;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;Lnet/minecraft/server/level/ThreadedLevelLightEngine;Ljava/util/function/Function;Lnet/minecraft/world/level/chunk/ChunkAccess;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> antimatter$load(ChunkStatus.LoadingTask task, ChunkStatus status, ServerLevel level,
            StructureTemplateManager templates, ThreadedLevelLightEngine light,
            Function<ChunkAccess, CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> full, ChunkAccess chunk,
            Operation<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> op) {
        if (status != ChunkStatus.INITIALIZE_LIGHT) return op.call(task, status, level, templates, light, full, chunk);
        return antimatter$gate(status, chunk, () -> op.call(task, status, level, templates, light, full, chunk));
    }

    @Unique
    private static CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> antimatter$gate(ChunkStatus status, ChunkAccess chunk,
            Supplier<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> step) {
        RegionGate.Kind kind = status == ChunkStatus.FEATURES ? RegionGate.Kind.FEATURES : status == ChunkStatus.INITIALIZE_LIGHT ? RegionGate.Kind.LIGHT_INIT : status == ChunkStatus.SPAWN ? RegionGate.Kind.SPAWN : null;
        if (kind == null) return step.get();
        long pos = chunk.getPos().toLong();
        long[] writes, reads = antimatter$none, starts = antimatter$none;
        boolean pooled = false;
        if (kind == RegionGate.Kind.FEATURES) {
            try {
                pooled = RegionGate.active();
                if (!pooled && !RegionGate.busy()) return step.get();
                starts = RegionGate.starts(chunk);
            } catch (Throwable t) {
                Guard.fail(Feature.WORLDGEN_FEATURES, t);
                if (!RegionGate.busy()) return step.get();
                pooled = false; // steps may still be running: wait behind all of them
            }
            writes = RegionGate.around(chunk.getPos());
            reads = RegionGate.around(chunk.getPos(), RegionGate.READ_RADIUS);
        } else {
            if (!RegionGate.active() && !RegionGate.busy()) return step.get();
            writes = new long[] {pos};
            if (kind == RegionGate.Kind.SPAWN) reads = RegionGate.around(chunk.getPos());
        }
        // The gate hands chunks through; the step's own answer is kept as it is.
        List<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> answer = new java.util.concurrent.CopyOnWriteArrayList<>();
        return RegionGate.run(kind, pos, writes, reads, starts, pooled, () -> step.get().thenApply(e -> {
            answer.add(e);
            return chunk;
        })).thenApply(c -> answer.get(0));
    }
}
