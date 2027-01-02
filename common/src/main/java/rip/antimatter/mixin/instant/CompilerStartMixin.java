package rip.antimatter.mixin.instant;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import rip.antimatter.start.Start;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The compiler reads the device's depth rules before the game takes over the window. */
@Mixin(GlslCompiler.class)
abstract class CompilerStartMixin {
    @WrapOperation(method = "createBaseShaderOptions", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;getDevice()Lcom/mojang/renderpearl/api/device/GpuDevice;"))
    private GpuDevice antimatter$compiling(Operation<GpuDevice> original) {
        return Start.COMPILING.isBound() ? Start.COMPILING.get() : original.call();
    }
}
