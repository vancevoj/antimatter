package ee.vance.antimatter.mixin.vulkan;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanQueue;
import ee.vance.antimatter.modern.QueueLane;
import ee.vance.antimatter.modern.QueueTimes;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkSemaphoreWaitInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The finished frame goes to the lane or is sent here (QueueLane); the clock around that and around waiting for the graphics card (QueueTimes). */
@Mixin(VulkanCommandEncoder.class)
abstract class QueueTimesMixin {
    @WrapOperation(method = "submit", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanQueue$Submission;close()V"))
    private void antimatter$submit(VulkanQueue.Submission s, Operation<Void> close) {
        QueueTimes.sent();
        if (QueueLane.take(s)) return;
        long t = System.nanoTime();
        close.call(s);
        QueueLane.inPlace(QueueTimes.end(QueueTimes.SUBMIT, t));
    }

    @WrapOperation(method = "awaitSubmitCompletion", at = @At(value = "INVOKE", target = "Lorg/lwjgl/vulkan/VK12;vkWaitSemaphores(Lorg/lwjgl/vulkan/VkDevice;Lorg/lwjgl/vulkan/VkSemaphoreWaitInfo;J)I"))
    private int antimatter$wait(VkDevice device, VkSemaphoreWaitInfo info, long timeout, Operation<Integer> wait) {
        long t = System.nanoTime();
        int r = wait.call(device, info, timeout);
        QueueTimes.end(timeout == 0 ? QueueTimes.POLL : QueueTimes.WAIT, t);
        return r;
    }
}
