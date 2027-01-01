package ee.vance.antimatter.mixin.wgpar;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.datafixers.util.Either;
import ee.vance.antimatter.worldgen.ParallelSteps;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

@Mixin(ChunkStatus.class)
abstract class GenerationSteps {
    // In 1.20.1 these steps are lambdas. Keep the future the game returns, including its failure side.
    @WrapMethod(method = "generate")
    private CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> antimatter$step(
            Executor workers, ServerLevel level, ChunkGenerator generator, StructureTemplateManager templates,
            ThreadedLevelLightEngine lights, Function<ChunkAccess, CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> finish,
            List<ChunkAccess> area, Operation<CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>>> original) {
        ChunkStatus status = (ChunkStatus) (Object) this;
        ParallelSteps.Step step = status == ChunkStatus.STRUCTURE_STARTS ? ParallelSteps.Step.STARTS
                : status == ChunkStatus.SURFACE ? ParallelSteps.Step.SURFACE
                : status == ChunkStatus.CARVERS ? ParallelSteps.Step.CARVERS : null;
        if (step == null || !ParallelSteps.active() || (generator.getClass() != net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator.class
                && generator.getClass() != net.minecraft.world.level.levelgen.FlatLevelSource.class)) {
            return original.call(workers, level, generator, templates, lights, finish, area);
        }
        return ParallelSteps.offload(() -> original.call(workers, level, generator, templates, lights, finish, area), step);
    }
}
