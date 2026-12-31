package ee.vance.antimatter.mixin.fixes;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import ee.vance.antimatter.modern.Leftovers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The card has finished everything, the device goes next: what is left is ours (Leftovers). */
@Mixin(VulkanDevice.class)
abstract class DeviceEndMixin {
    @Inject(method = "close", at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/vma/Vma;vmaDestroyAllocator(J)V"))
    private void antimatter$rest(CallbackInfo ci) {
        Leftovers.giveBack();
    }
}
