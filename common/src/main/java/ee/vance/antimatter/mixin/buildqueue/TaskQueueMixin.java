package ee.vance.antimatter.mixin.buildqueue;

import ee.vance.antimatter.modern.BuildQueue;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionTaskDynamicQueue;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** chunks.buildQueue: the waiting sections lie in a {@link BuildQueue}, whoever asks for them. */
@Mixin(SectionTaskDynamicQueue.class)
abstract class TaskQueueMixin {
    @Inject(method = "add", at = @At("HEAD"), cancellable = true)
    private void antimatter$add(SectionRenderDispatcher.RenderSection.SectionTask task, CallbackInfo ci) {
        BuildQueue q = ((SectionTaskDynamicQueue) (Object) this).antimatter$queue;
        if (q == null) return;
        q.add(task);
        ci.cancel();
    }

    @Inject(method = "poll", at = @At("HEAD"), cancellable = true)
    private void antimatter$poll(Vec3 camera, CallbackInfoReturnable<SectionRenderDispatcher.RenderSection.SectionTask> ci) {
        BuildQueue q = ((SectionTaskDynamicQueue) (Object) this).antimatter$queue;
        if (q != null) ci.setReturnValue(q.poll(camera));
    }

    @Inject(method = "size", at = @At("HEAD"), cancellable = true)
    private void antimatter$size(CallbackInfoReturnable<Integer> ci) {
        BuildQueue q = ((SectionTaskDynamicQueue) (Object) this).antimatter$queue;
        if (q != null) ci.setReturnValue(q.size());
    }

    @Inject(method = "clear", at = @At("HEAD"), cancellable = true)
    private void antimatter$clear(CallbackInfo ci) {
        BuildQueue q = ((SectionTaskDynamicQueue) (Object) this).antimatter$queue;
        if (q == null) return;
        q.clear();
        ci.cancel();
    }
}
