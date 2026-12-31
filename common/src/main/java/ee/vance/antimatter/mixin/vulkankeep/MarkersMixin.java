package ee.vance.antimatter.mixin.vulkankeep;

import ee.vance.antimatter.core.Feature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * gpu.noMarkers: at the beginning and the end of every pass the game lets the graphics card write down twice how far it is,
 * so that a report about a driver that stopped can say in which pass. Nobody looks at it otherwise, and it is about a tenth of
 * what the driver is asked for in a frame. {@code -Dantimatter.gpuMarkers=true} keeps it, for whoever looks for such a stop.
 */
@Mixin(targets = "com.mojang.renderpearl.backend.vulkan.checkpoints.AbstractCheckpointStorage")
abstract class MarkersMixin {
    @Unique private static final boolean antimatter$KEEP = false;

    @Inject(method = "recordCheckpoint(Lorg/lwjgl/vulkan/VkCommandBuffer;Lcom/mojang/renderpearl/backend/vulkan/checkpoints/CheckpointExtension$CheckpointType;Ljava/util/function/Supplier;)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$none(CallbackInfo ci) {
        if (Feature.NO_MARKERS.on() && !antimatter$KEEP) ci.cancel();
    }
}
