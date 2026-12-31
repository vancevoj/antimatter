package ee.vance.antimatter.mixin.fixes;

import com.mojang.renderpearl.backend.vulkan.VulkanUtils;
import ee.vance.antimatter.probe.GpuReset;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The game asks for this text only when the graphics card is gone or silent, and ends right after: the last moment to write down what ran. */
@Mixin(VulkanUtils.class)
abstract class VulkanLostMixin {
    @Inject(method = "formatCheckpoints", at = @At("HEAD"))
    private static void antimatter$lost(CallbackInfoReturnable<String> ci) {
        try {
            GpuReset.fatal();
        } catch (Throwable t) {
            // the game's own report matters more
        }
    }
}
