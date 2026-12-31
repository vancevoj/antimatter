package ee.vance.antimatter.mixin.mouse;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.device.GpuSurface;
import ee.vance.antimatter.frame.MouseHooks;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The wait for the next free image of the screen lies between reading the mouse and setting the camera. */
@Mixin(Minecraft.class)
abstract class LateMouseMixin {
    @WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;acquireNextTexture()V"))
    private void antimatter$wait(GpuSurface surface, Operation<Void> original) {
        long from = System.nanoTime();
        original.call(surface);
        MouseHooks.afterWait((Minecraft) (Object) this, System.nanoTime() - from);
    }
}
