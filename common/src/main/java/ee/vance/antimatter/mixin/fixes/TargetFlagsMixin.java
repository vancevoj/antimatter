package ee.vance.antimatter.mixin.fixes;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import ee.vance.antimatter.modern.PlainTargets;
import org.lwjgl.vulkan.VkImageCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** How a picture is laid out in memory is decided when it is made. */
@Mixin(VulkanGpuTexture.class)
abstract class TargetFlagsMixin {
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/vulkan/VkImageCreateInfo;flags(I)Lorg/lwjgl/vulkan/VkImageCreateInfo;"))
    private VkImageCreateInfo antimatter$flags(VkImageCreateInfo info, int flags, Operation<VkImageCreateInfo> original, @Local(argsOnly = true) VulkanDevice device,
                                               @Local(argsOnly = true, ordinal = 0) int usage, @Local(argsOnly = true) GpuFormat format, @Local(argsOnly = true, ordinal = 1) int width, @Local(argsOnly = true, ordinal = 2) int height) {
        return original.call(info, PlainTargets.flags(device, usage, format, width, height, flags));
    }
}
