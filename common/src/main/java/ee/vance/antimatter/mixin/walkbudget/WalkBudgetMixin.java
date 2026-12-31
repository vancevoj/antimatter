package ee.vance.antimatter.mixin.walkbudget;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.Inject;

import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.function.Consumer;

/**
 * terrain.walkBudget: finished sections and arriving chunks open the way to the sections behind them, and the game walks on
 * from there in the same frame, however far it goes: 5 ms and more while a world comes up. Here a tenth of a frame's time is
 * enough for one frame (at least half a millisecond), and the next one goes on where this one stopped. The walk a worker does
 * for a new place of the camera is left alone.
 */
@Mixin(SectionOcclusionGraph.class)
abstract class WalkBudgetMixin {
    /** What the last frame did not get to, and the graph it belongs to (told by its queue). */
    @Unique private Queue<SectionOcclusionGraph.Node> antimatter$left;
    @Unique private Object antimatter$leftOf, antimatter$graph;
    /** The queue this thread walks now, and until when. */
    @Unique private volatile Queue<?> antimatter$now;
    @Unique private long antimatter$until, antimatter$last;
    @Unique private int antimatter$steps;

    @WrapOperation(method = "runPartialUpdate", at = @At(value = "INVOKE", ordinal = 0, target = "Ljava/util/concurrent/BlockingQueue;isEmpty()Z"))
    private boolean antimatter$more(BlockingQueue<?> graph, Operation<Boolean> original) {
        if (this.antimatter$leftOf != graph) this.antimatter$left = null; // another graph has taken its place, with a queue of its own
        this.antimatter$graph = graph;
        return original.call(graph) && this.antimatter$left == null;
    }

    @WrapOperation(method = "runPartialUpdate", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;runUpdates(Lnet/minecraft/client/renderer/SectionOcclusionGraph$GraphStorage;Lnet/minecraft/world/phys/Vec3;Ljava/util/Queue;ZLjava/util/function/Consumer;Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;)V"))
    private void antimatter$walk(SectionOcclusionGraph self, SectionOcclusionGraph.GraphStorage storage, Vec3 camera, Queue<SectionOcclusionGraph.Node> queue, boolean cull, Consumer<SectionRenderDispatcher.RenderSection> added, LongOpenHashSet empty, LongOpenHashSet loaded, Operation<Void> original) {
        Queue<SectionOcclusionGraph.Node> left = this.antimatter$left, walk = queue;
        if (left != null) {
            left.addAll(queue);
            walk = left;
            this.antimatter$left = null;
        }
        long now = System.nanoTime(), frame = now - this.antimatter$last;
        this.antimatter$last = now;
        this.antimatter$until = now + Math.clamp(frame / 10, 500_000L, 5_000_000L);
        this.antimatter$steps = 0;
        this.antimatter$now = Feature.WALK_BUDGET.on() ? walk : null;
        try {
            original.call(self, storage, camera, walk, cull, added, empty, loaded);
        } finally {
            this.antimatter$now = null;
        }
        if (!walk.isEmpty()) {
            this.antimatter$left = walk;
            this.antimatter$leftOf = this.antimatter$graph;
        }
    }

    @WrapOperation(method = "runUpdates", at = @At(value = "INVOKE", target = "Ljava/util/Queue;isEmpty()Z"))
    private boolean antimatter$enough(Queue<?> queue, Operation<Boolean> original) {
        return original.call(queue) || queue == this.antimatter$now && (++this.antimatter$steps & 15) == 0 && System.nanoTime() > this.antimatter$until;
    }

    /** Another world, or none: what is left over would keep the sections of the old one, and through them all of it. */
    @Inject(method = "waitAndReset", at = @At("HEAD"))
    private void antimatter$forget(CallbackInfo ci) {
        this.antimatter$left = null;
        this.antimatter$leftOf = this.antimatter$graph = null;
    }
}
