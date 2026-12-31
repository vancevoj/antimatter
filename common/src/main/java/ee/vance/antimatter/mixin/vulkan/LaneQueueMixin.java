package ee.vance.antimatter.mixin.vulkan;

import com.mojang.renderpearl.backend.vulkan.VulkanQueue;
import ee.vance.antimatter.modern.QueueLane;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Waiting for the queue to run empty is a use of the queue (QueueLane). */
@Mixin(VulkanQueue.class)
abstract class LaneQueueMixin {
    @Inject(method = "waitIdle", at = @At("HEAD"))
    private void antimatter$mine(CallbackInfo ci) {
        QueueLane.join();
    }
}
