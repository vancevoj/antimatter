package ee.vance.antimatter.mixin.swapimages;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSurface;
import ee.vance.antimatter.core.Feature;
import org.lwjgl.vulkan.VkSurfaceCapabilitiesKHR;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * gpu.spareImages: the game asks for three pictures to draw into in turns. Without VSync the desktop may hold two of them, the
 * one on the screen and the next one, and the graphics card is still at work on the third: then the game waits until the screen
 * is through with its picture. Two more and one is always free. With VSync more pictures would only mean later pictures: three stay.
 */
@Mixin(VulkanGpuSurface.class)
abstract class SwapchainImagesMixin {
    @WrapOperation(method = "configure", at = @At(value = "INVOKE", target = "Ljava/lang/Math;clamp(JII)I"))
    private int antimatter$spare(long three, int least, int most, Operation<Integer> clamp, @Local(argsOnly = true) GpuSurface.Configuration config) {
        boolean free = config.presentMode() == GpuSurface.PresentMode.MAILBOX || config.presentMode() == GpuSurface.PresentMode.IMMEDIATE;
        return clamp.call(free && Feature.SPARE_IMAGES.on() ? 5L : three, least, most);
    }

    /** Minecraft 26.4 takes three or the least there may be, and does not ask for the most. */
    @WrapOperation(method = "configure", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I"))
    private int antimatter$spareOlder(int three, int least, Operation<Integer> max, @Local(argsOnly = true) GpuSurface.Configuration config, @Local VkSurfaceCapabilitiesKHR can) {
        boolean free = config.presentMode() == GpuSurface.PresentMode.MAILBOX || config.presentMode() == GpuSurface.PresentMode.IMMEDIATE;
        if (three != 3 || !free || !Feature.SPARE_IMAGES.on()) return max.call(three, least);
        int most = can.maxImageCount() == 0 ? Integer.MAX_VALUE : can.maxImageCount();
        return Math.clamp(5L, least, Math.max(least, most));
    }
}
