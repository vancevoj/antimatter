package ee.vance.antimatter.mixin.lane;

import ee.vance.antimatter.lane.Lane;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Nothing the running picture may still use is thrown away under it. */
@Mixin({com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer.Direct.class, VulkanGpuTexture.class, VulkanGpuTextureView.class})
public abstract class ClosedLaneMixin {
    @Inject(method = "close", at = @At("HEAD"))
    private void antimatter$free(CallbackInfo ci) {
        Lane.join();
    }
}
