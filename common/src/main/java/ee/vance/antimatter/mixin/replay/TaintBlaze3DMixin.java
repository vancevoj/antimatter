package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.Blaze3D;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sentinel: GLFW time. */
@Mixin(Blaze3D.class)
public abstract class TaintBlaze3DMixin {
    @ModifyReturnValue(require = 0, method = "getTime", at = @At("RETURN"))
    private static double antimatter$time(double v) {
        if (Taint.on) {
            Taint.mark(Taint.TIME | Taint.CLOCK);
        }
        return v;
    }
}
