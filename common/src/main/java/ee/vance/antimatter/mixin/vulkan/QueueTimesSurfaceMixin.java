package ee.vance.antimatter.mixin.vulkan;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSurface;
import ee.vance.antimatter.modern.QueueLane;
import ee.vance.antimatter.modern.QueueTimes;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPresentInfoKHR;
import org.lwjgl.vulkan.VkQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.IntBuffer;

/** The clock around the present and the next image (QueueTimes). */
@Mixin(VulkanGpuSurface.class)
abstract class QueueTimesSurfaceMixin {
    @WrapOperation(method = "acquireNextTexture", at = @At(value = "INVOKE", target = "Lorg/lwjgl/vulkan/KHRSwapchain;vkAcquireNextImageKHR(Lorg/lwjgl/vulkan/VkDevice;JJJJLjava/nio/IntBuffer;)I"))
    private int antimatter$acquire(VkDevice device, long swapchain, long timeout, long semaphore, long fence, IntBuffer index, Operation<Integer> acquire) {
        long t = System.nanoTime();
        int r = acquire.call(device, swapchain, timeout, semaphore, fence, index);
        t = QueueTimes.end(QueueTimes.ACQUIRE, t);
        if (!QueueLane.here()) QueueLane.inPlace(t);
        return r;
    }

    @WrapOperation(method = "present", at = @At(value = "INVOKE", target = "Lorg/lwjgl/vulkan/KHRSwapchain;vkQueuePresentKHR(Lorg/lwjgl/vulkan/VkQueue;Lorg/lwjgl/vulkan/VkPresentInfoKHR;)I"))
    private int antimatter$present(VkQueue queue, VkPresentInfoKHR info, Operation<Integer> present) {
        long t = System.nanoTime();
        int r = present.call(queue, info);
        t = QueueTimes.end(QueueTimes.PRESENT, t);
        QueueTimes.shown();
        if (!QueueLane.here()) QueueLane.inPlace(t);
        return r;
    }

    @Inject(method = "acquireNextTexture", at = @At("RETURN"))
    private void antimatter$begun(CallbackInfo ci) {
        if (!QueueLane.here()) QueueTimes.begun();
    }

    @Inject(method = "configure", at = @At("RETURN"))
    private void antimatter$mode(GpuSurface.Configuration config, CallbackInfo ci) {
        QueueTimes.mode(config.presentMode());
    }
}
