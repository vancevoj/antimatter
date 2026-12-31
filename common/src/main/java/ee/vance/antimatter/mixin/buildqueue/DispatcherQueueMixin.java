package ee.vance.antimatter.mixin.buildqueue;

import ee.vance.antimatter.modern.BuildQueue;
import ee.vance.antimatter.modern.Builders;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionTaskDynamicQueue;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** chunks.buildQueue: sections are built by threads of their own (see {@link Builders}). */
@Mixin(SectionRenderDispatcher.class)
abstract class DispatcherQueueMixin {
    @Shadow @Final private SectionTaskDynamicQueue queue;
    @Shadow private volatile boolean closed;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$queue(CallbackInfo ci) {
        if (Builders.on()) queue.antimatter$queue = new BuildQueue();
    }

    @Inject(method = "schedule", at = @At("HEAD"), cancellable = true)
    private void antimatter$schedule(SectionRenderDispatcher.RenderSection.SectionTask task, CallbackInfo ci) {
        BuildQueue q = queue.antimatter$queue;
        if (q == null) return;
        ci.cancel();
        if (closed) return;
        q.add(task);
        Builders.serve((SectionRenderDispatcher) (Object) this, q);
    }

    @Inject(method = "dispose", at = @At("HEAD"))
    private void antimatter$leave(CallbackInfo ci) {
        Builders.leave((SectionRenderDispatcher) (Object) this);
    }
}
