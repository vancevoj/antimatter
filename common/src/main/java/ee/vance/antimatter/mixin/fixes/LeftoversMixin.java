package ee.vance.antimatter.mixin.fixes;

import com.mojang.renderpearl.backend.vulkan.Destroyable;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import com.mojang.renderpearl.backend.vulkan.VulkanQueryPool;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import ee.vance.antimatter.modern.Leftovers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What exists on the graphics card, so that nothing outlives it (Leftovers). */
@Mixin({VulkanGpuBuffer.Direct.class, VulkanGpuTexture.class, VulkanGpuTextureView.class, VulkanGpuSampler.class, VulkanQueryPool.class, VulkanRenderPipeline.class})
abstract class LeftoversMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$made(CallbackInfo ci) {
        Leftovers.made((Destroyable) this);
    }

    @Inject(method = "destroy", at = @At("HEAD"))
    private void antimatter$gone(CallbackInfo ci) {
        Leftovers.gone((Destroyable) this);
    }
}
