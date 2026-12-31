package ee.vance.antimatter.mixin.rings;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.join.StrongholdRings;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** join.strongholdRings: the ring search's executor (see {@link StrongholdRings}). */
@Mixin(ChunkGeneratorStructureState.class)
abstract class StructureStateRingsMixin {
    @WrapOperation(method = "getRingPositionsFor", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/CompletableFuture;join()Ljava/lang/Object;"))
    private Object antimatter$ringJoin(CompletableFuture<?> future, Operation<Object> original) {
        return Feature.JOIN_RINGS.on() ? StrongholdRings.join(future) : original.call(future);
    }

    @ModifyArg(method = "generateRingPositions", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/CompletableFuture;supplyAsync(Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"), index = 1)
    private Executor antimatter$ringExecutor(Executor vanilla) {
        return StrongholdRings.executor(vanilla);
    }
}
