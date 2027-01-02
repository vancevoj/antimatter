package rip.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;

/** Render thread only. No command buffer is used for OpenGL. */
public final class Backend {
    private static Boolean vulkan;

    public static boolean vulkan() {
        if (vulkan == null) vulkan = RenderSystem.getDevice().createCommandEncoder() instanceof FrontendCommandEncoder f
            && f.backend() instanceof VulkanCommandEncoder;
        return vulkan;
    }

    public interface Encoder extends Occlusion.Encoder {}
}
