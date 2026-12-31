package ee.vance.antimatter.mixin.replay;

import com.mojang.blaze3d.vertex.Tesselator;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sentinel: the global Tesselator bypasses the buffer source we hand out. */
@Mixin(Tesselator.class)
public abstract class TaintTesselatorMixin {
    @Inject(require = 0, method = "getBuilder", at = @At("HEAD"))
    private void antimatter$begin(CallbackInfoReturnable<?> cir) {
        if (Taint.on) {
            Taint.mark(Taint.GL);
        }
    }
}
