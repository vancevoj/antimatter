package rip.antimatter.mixin.opengl;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import rip.antimatter.core.Feature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Asking for errors after every copy makes the processor wait for the driver's own thread, twice per copy. */
@Mixin(GlCommandEncoder.class)
abstract class GlErrorMixin {
    @WrapOperation(method = {"writeToTexture", "copyBufferToTexture", "copyTextureToTexture"}, at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_getError()I", remap = false))
    private int antimatter$noError(Operation<Integer> original) {
        return Feature.GL_LEAN.on() ? 0 : original.call();
    }

    @WrapOperation(method = {"writeToTexture", "copyBufferToTexture", "copyTextureToTexture"}, at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;clearGlErrors()V"))
    private void antimatter$noClear(Operation<Void> original) {
        if (!Feature.GL_LEAN.on()) original.call();
    }
}
