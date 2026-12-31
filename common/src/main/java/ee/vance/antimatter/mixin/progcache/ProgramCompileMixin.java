package ee.vance.antimatter.mixin.progcache;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.shaders.Program;
import ee.vance.antimatter.gpu.gl.ProgramCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * shaders.programCache: a shader of a program the cache may hold (terrain variants, a shader host's instances) gets
 * its source but no compile here; the link compiles it only when the program is not on disk (ProgramCache.link).
 */
@Mixin(Program.class)
abstract class ProgramCompileMixin {
    @Shadow
    private int id;

    @WrapOperation(method = "compileShaderInternal", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/GlStateManager;glCompileShader(I)V"))
    private static void antimatter$deferCompile(int shader, Operation<Void> original, @Local(argsOnly = true, ordinal = 0) String name) {
        if (ProgramCache.defer(name)) {
            ProgramCache.deferred(shader);
            return;
        }
        original.call(shader);
    }

    @WrapOperation(method = "compileShaderInternal", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/GlStateManager;glGetShaderi(II)I"))
    private static int antimatter$deferredStatus(int shader, int pname, Operation<Integer> original) {
        return ProgramCache.isDeferred(shader) ? 1 : original.call(shader, pname);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void antimatter$closed(CallbackInfo ci) {
        if (id != -1) {
            ProgramCache.deleted(id);
        }
    }
}
