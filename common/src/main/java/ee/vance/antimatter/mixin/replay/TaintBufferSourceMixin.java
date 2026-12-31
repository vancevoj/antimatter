package ee.vance.antimatter.mixin.replay;

import ee.vance.antimatter.replay.Taint;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sentinel: writes into any buffer source other than the recorder we passed (the recorder overrides these methods,
 * so they only fire for foreign sources).
 */
@Mixin(MultiBufferSource.BufferSource.class)
public abstract class TaintBufferSourceMixin {
    @Inject(require = 0, method = "getBuffer", at = @At("HEAD"))
    private void antimatter$get(CallbackInfoReturnable<?> cir) {
        if (Taint.on) {
            Taint.mark(Taint.FOREIGN_BUFFER);
        }
    }

    @Inject(require = 0, method = {"endBatch()V", "endBatch(Lnet/minecraft/client/renderer/RenderType;)V", "endLastBatch"}, at = @At("HEAD"))
    private void antimatter$flush(CallbackInfo ci) {
        if (Taint.on) {
            Taint.mark(Taint.FOREIGN_BUFFER);
        }
    }
}
