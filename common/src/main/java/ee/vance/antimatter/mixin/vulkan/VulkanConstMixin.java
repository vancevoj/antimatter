package ee.vance.antimatter.mixin.vulkan;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.renderpearl.backend.vulkan.VulkanConst;
import ee.vance.antimatter.modern.Occlusion;
import org.lwjgl.vulkan.VK12;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Buffers that compute shaders may write (Occlusion). */
@Mixin(VulkanConst.class)
abstract class VulkanConstMixin {
    @ModifyReturnValue(method = "bufferUsageToVk", at = @At("RETURN"))
    private static int antimatter$storage(int vk, int usage) {
        return (usage & Occlusion.STORAGE) != 0 ? vk | VK12.VK_BUFFER_USAGE_STORAGE_BUFFER_BIT : vk;
    }
}
