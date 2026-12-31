package ee.vance.antimatter.mixin.replay;

import com.mojang.blaze3d.pipeline.RenderTarget;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sentinel: render target switches (portals, mirrors, screens drawn into textures). */
@Mixin(RenderTarget.class)
public abstract class TaintRenderTargetMixin {
    @Inject(require = 0, method = {"bindWrite", "bindRead", "clear"}, at = @At("HEAD"))
    private void antimatter$target(CallbackInfo ci) {
        if (Taint.on) {
            Taint.mark(Taint.GL);
        }
    }
}
