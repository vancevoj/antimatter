package rip.antimatter.mixin.swapimages;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSurface;
import rip.antimatter.core.Feature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * gpu.spareImages: the game asks for three pictures to draw into in turns. Without VSync the desktop may hold two of them, the
 * one on the screen and the next one, and the graphics card is still at work on the third: then the game waits until the screen
 * is through with its picture. Two more and one is always free. With VSync more pictures would only mean later pictures: three stay.
 */
@Mixin(VulkanGpuSurface.class)
abstract class SwapchainImagesMixin {
    @WrapOperation(method = "configure", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I"))
    private int antimatter$spare(int three, int least, Operation<Integer> maximum, @Local org.lwjgl.vulkan.VkSurfaceCapabilitiesKHR limits, @Local(argsOnly = true) GpuSurface.Configuration config) {
        boolean free = config.presentMode() == GpuSurface.PresentMode.MAILBOX || config.presentMode() == GpuSurface.PresentMode.IMMEDIATE;
        int normal = maximum.call(three, least);
        if (three != 3 || !free || !Feature.SPARE_IMAGES.on()) return normal;
        int most = limits.maxImageCount();
        int wanted = Math.max(normal, 5);
        return most == 0 ? wanted : Math.min(most, wanted);
    }
}
