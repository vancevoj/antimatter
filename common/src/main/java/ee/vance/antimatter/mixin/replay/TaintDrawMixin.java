package ee.vance.antimatter.mixin.replay;

import com.mojang.blaze3d.vertex.BufferUploader;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sentinel: immediate draws issued from inside a renderer. */
@Mixin(BufferUploader.class)
public abstract class TaintDrawMixin {
    @Inject(require = 0, method = {"drawWithShader", "draw"}, at = @At("HEAD"))
    private static void antimatter$draw(CallbackInfo ci) {
        if (Taint.on) {
            Taint.mark(Taint.GL);
        }
    }
}
