package ee.vance.antimatter.mixin.vulkan;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.device.GpuSurface;
import ee.vance.antimatter.modern.Waits;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Measures how long a frame waits for its place on the screen (Waits). */
@Mixin(Minecraft.class)
abstract class WaitScreenMixin {
    @WrapOperation(method = "renderFrame", at = {@At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;acquireNextTexture()V"),
            @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V")})
    private void antimatter$wait(GpuSurface screen, Operation<Void> original) {
        long t = System.nanoTime();
        original.call(screen);
        Waits.add(t);
    }
}
