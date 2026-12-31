package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.replay.Taint;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sentinel: renderers that fetch the frame timer themselves instead of using the partial tick they were given. */
@Mixin(DeltaTracker.Timer.class)
public abstract class TaintTimerMixin {
    @ModifyReturnValue(require = 0, method = {"getGameTimeDeltaPartialTick", "getGameTimeDeltaTicks", "getRealtimeDeltaTicks"}, at = @At("RETURN"))
    private float antimatter$timer(float v) {
        if (Taint.on) {
            Taint.mark(Taint.TIME | Taint.CLOCK);
        }
        return v;
    }
}
