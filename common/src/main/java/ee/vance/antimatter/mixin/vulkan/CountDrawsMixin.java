package ee.vance.antimatter.mixin.vulkan;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import ee.vance.antimatter.modern.CountedDraws;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The second step of land that was looked at (Occlusion) has as many draws as the graphics card found. */
@Mixin(VulkanRenderPass.class)
abstract class CountDrawsMixin {
    @WrapOperation(method = "drawIndexedIndirect", at = @At(value = "INVOKE", target = "Lorg/lwjgl/vulkan/VK12;vkCmdDrawIndexedIndirect(Lorg/lwjgl/vulkan/VkCommandBuffer;JJII)V"))
    private void antimatter$count(VkCommandBuffer c, long buffer, long offset, int count, int stride, Operation<Void> original) {
        long at = CountedDraws.at(buffer, offset);
        if (at < 0) original.call(c, buffer, offset, count, stride);
        else VK12.vkCmdDrawIndexedIndirectCount(c, buffer, offset, CountedDraws.numbers(), at, count, stride);
    }
}
