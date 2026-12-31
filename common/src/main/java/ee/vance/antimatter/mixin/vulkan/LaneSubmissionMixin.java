package ee.vance.antimatter.mixin.vulkan;

import com.mojang.renderpearl.backend.vulkan.VulkanQueue;
import ee.vance.antimatter.modern.QueueLane;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Whoever sends something else to the queue waits until the lane is through with it (QueueLane). */
@Mixin(VulkanQueue.Submission.class)
abstract class LaneSubmissionMixin {
    @Inject(method = "close", at = @At("HEAD"))
    private void antimatter$mine(CallbackInfo ci) {
        QueueLane.join();
    }
}
