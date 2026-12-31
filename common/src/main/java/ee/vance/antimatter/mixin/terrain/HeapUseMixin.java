package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.modern.Direct;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The land's memory may be read in another way as well (Direct). */
@Mixin(targets = "com.mojang.blaze3d.vertex.UberGpuBuffer$UberGpuBufferHeap")
abstract class HeapUseMixin {
    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuDevice;createBuffer(Ljava/util/function/Supplier;IJ)Lcom/mojang/renderpearl/api/buffers/GpuBuffer;"), index = 1)
    private int antimatter$use(int usage) {
        return Direct.use(usage);
    }
}
