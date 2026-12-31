package ee.vance.antimatter.mixin.batch;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.batch.Batcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Global uniforms the closed runs were emitted under (shader colour, lights, fog, matrices): vanilla had drawn those
 * runs at their switches, before any such change, so they are drawn before the change here too.
 */
@Mixin(RenderSystem.class)
public abstract class BatchUniformMixin {
    private static void antimatter$flush() {
        if (Batcher.hasClosed() && !Batcher.flushing()) {
            Batcher.flushBeforeForeignDraw();
        }
    }

    @Inject(require = 0, method = {"setShaderColor", "setShaderLights", "setShaderFogStart", "setShaderFogEnd", "setShaderFogShape",
            "setProjectionMatrix", "applyModelViewMatrix", "setShaderGlintAlpha(F)V"}, at = @At("HEAD"))
    private static void antimatter$uniform(CallbackInfo ci) {
        antimatter$flush();
    }

    @Inject(require = 0, method = "setShaderFogColor(FFFF)V", at = @At("HEAD"))
    private static void antimatter$fogColor(float r, float g, float b, float a, CallbackInfo ci) {
        antimatter$flush();
    }
}
