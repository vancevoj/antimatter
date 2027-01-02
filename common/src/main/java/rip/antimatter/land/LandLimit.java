package rip.antimatter.land;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import org.lwjgl.opengl.GL31;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;

/** This client's DeviceLimits does not expose the capacity of a texel buffer. */
final class LandLimit {
    private LandLimit() {}

    static long elements() {
        if (RenderSystem.getDevice().createCommandEncoder() instanceof FrontendCommandEncoder front) {
            if (front.backend() instanceof VulkanCommandEncoder vk) {
                try (var stack = MemoryStack.stackPush()) {
                    var card = VkPhysicalDeviceProperties.malloc(stack);
                    VK12.vkGetPhysicalDeviceProperties(vk.device.vkDevice().getPhysicalDevice(), card);
                    return Integer.toUnsignedLong(card.limits().maxTexelBufferElements());
                }
            }
            if (front.backend() instanceof GlCommandEncoder)
                return Math.max(0, GL31.glGetInteger(GL31.GL_MAX_TEXTURE_BUFFER_SIZE));
        }
        throw new IllegalStateException("Unknown graphics backend for distant land");
    }
}
