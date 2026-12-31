package ee.vance.antimatter.plain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.frame.GraphMarch;
import ee.vance.antimatter.join.JoinFirstView;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.LinkedHashSet;
import java.util.Queue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;

/** The walk over the reachable sections, which this version does in the level renderer. */
@Mixin(LevelRenderer.class)
abstract class GraphWalkMixin {
    @Shadow private ViewArea viewArea;

    @Inject(method = "updateRenderChunks", at = @At("HEAD"))
    private void antimatter$marchBegin(LinkedHashSet<?> sections, @Coerce Object nodes, Vec3 camera, Queue<?> queue, boolean smartCull, CallbackInfo ci) {
        GraphMarch.begin(nodes);
    }

    @Inject(method = "updateRenderChunks", at = @At("RETURN"))
    private void antimatter$marchEnd(CallbackInfo ci) { GraphMarch.end(); }

    @WrapOperation(method = "updateRenderChunks", at = @At(value = "NEW", target = "(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 antimatter$marchStart(double x, double y, double z, Operation<Vec3> original, @Local(argsOnly = true) Vec3 camera) {
        return GraphMarch.start(viewArea, camera, x, y, z, original);
    }

    /** First view: while "Loading terrain" is up, the whole walk runs right here instead of waiting for a worker. */
    @WrapOperation(method = "setupRender", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/ExecutorService;submit(Ljava/lang/Runnable;)Ljava/util/concurrent/Future;"))
    private Future<?> antimatter$inline(ExecutorService pool, Runnable walk, Operation<Future<?>> original) {
        if (!JoinFirstView.inlineGraph()) return original.call(pool, walk);
        FutureTask<Object> f = new FutureTask<>(walk, null);
        f.run();
        return f;
    }
}
