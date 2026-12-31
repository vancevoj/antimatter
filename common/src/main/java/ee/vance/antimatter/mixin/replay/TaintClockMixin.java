package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.replay.Taint;
import net.minecraft.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sentinel: wall clock reads (animations driven by real time). */
@Mixin(Util.class)
public abstract class TaintClockMixin {
    @ModifyReturnValue(require = 0, method = {"getMillis", "getNanos", "getEpochMillis"}, at = @At("RETURN"))
    private static long antimatter$clock(long v) {
        if (Taint.on) {
            Taint.mark(Taint.TIME | Taint.CLOCK);
        }
        return v;
    }
}
