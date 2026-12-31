package ee.vance.antimatter.mixin.lane;

import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import ee.vance.antimatter.lane.Lane;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only one thread at a time writes commands for the graphics card: the game thread waits until the picture is sent. (New textures write one too.) */
@Mixin(FrontendGpuDevice.class)
public abstract class DeviceLaneMixin {
    @Inject(method = {"createCommandEncoder", "createTexture(Ljava/util/function/Supplier;ILcom/mojang/renderpearl/api/GpuFormat;IIII)Lcom/mojang/renderpearl/api/textures/GpuTexture;",
            "createTexture(Ljava/lang/String;ILcom/mojang/renderpearl/api/GpuFormat;IIII)Lcom/mojang/renderpearl/api/textures/GpuTexture;", "createTimestampQueryPool"}, at = @At("HEAD"))
    private void antimatter$join(CallbackInfoReturnable<?> ci) {
        Lane.join();
    }
}
