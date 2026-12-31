package ee.vance.antimatter.mixin.vulkan;

import ee.vance.antimatter.modern.Repeats;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Names for passes, draws and buffers that only a graphics debugger shows: told to the driver only when one is there (Repeats). */
@Mixin(targets = "com.mojang.renderpearl.backend.vulkan.VulkanDebug$Enabled")
abstract class LabelsMixin {
    @Shadow @Final private int severityBitmask;

    @Inject(method = {"beginDebugGroup", "endDebugGroup", "setObjectName(Lorg/lwjgl/vulkan/VkDevice;IJLjava/lang/String;)V", "setObjectName(Lorg/lwjgl/vulkan/VkDevice;IJLjava/util/function/Supplier;)V"},
            at = @At("HEAD"), cancellable = true)
    private void antimatter$quiet(CallbackInfo ci) {
        if (severityBitmask == 0 && !Repeats.named) ci.cancel();
    }
}
