package ee.vance.antimatter.mixin.joinmesh;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.join.JoinFirstView;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;

/** First view: while "Loading terrain" is up, the occlusion graph's full rebuild runs right here, not in the pool. */
@Mixin(SectionOcclusionGraph.class)
public abstract class OcclusionGraphFirstViewMixin {
    @WrapOperation(method = "scheduleFullUpdate", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/ExecutorService;submit(Ljava/lang/Runnable;)Ljava/util/concurrent/Future;"))
    private Future<?> antimatter$inline(ExecutorService pool, Runnable task, Operation<Future<?>> op) {
        if (JoinFirstView.inlineGraph()) {
            FutureTask<Object> f = new FutureTask<>(task, null);
            f.run();
            return f;
        }
        return op.call(pool, task);
    }
}
