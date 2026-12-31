package ee.vance.antimatter.mixin.progcache;

import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.frontend.shaders.PipelineValidator;
import ee.vance.antimatter.boot.ShaderFile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;

/** A module from the file was checked before it was put there, byte for byte the same. */
@Mixin(PipelineValidator.class)
abstract class CheckOnceMixin {
    @Inject(method = "validateSPIRV", at = @At("HEAD"), cancellable = true)
    private static void antimatter$once(String name, ByteBuffer spirv, ShaderType type, CallbackInfo ci) {
        if (ShaderFile.checked(spirv)) ci.cancel();
    }
}
