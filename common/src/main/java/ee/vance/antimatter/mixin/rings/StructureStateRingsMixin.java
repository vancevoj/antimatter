package ee.vance.antimatter.mixin.rings;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.join.StrongholdRings;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.ExecutorService;

/** join.strongholdRings: the ring search's executor (see {@link StrongholdRings}). */
@Mixin(ChunkGeneratorStructureState.class)
public abstract class StructureStateRingsMixin {
    @WrapOperation(method = "getRingPositionsFor", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/CompletableFuture;join()Ljava/lang/Object;"))
    private Object antimatter$ringJoin(java.util.concurrent.CompletableFuture<?> future, Operation<Object> original) {
        return ee.vance.antimatter.core.Feature.JOIN_RINGS.on() ? StrongholdRings.join(future) : original.call(future);
    }

    @WrapOperation(method = "generateRingPositions", at = @At(value = "INVOKE", target = "Lnet/minecraft/Util;backgroundExecutor()Ljava/util/concurrent/ExecutorService;"))
    private ExecutorService antimatter$ringExecutor(Operation<ExecutorService> original) {
        ExecutorService vanilla = original.call();
        java.util.concurrent.Executor e = StrongholdRings.executor(vanilla);
        return e instanceof ExecutorService es ? es : vanilla;
    }
}
