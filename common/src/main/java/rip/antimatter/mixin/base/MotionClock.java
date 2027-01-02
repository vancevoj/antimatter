package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.util.Timer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Timer.class)
abstract class MotionClock {
    @Shadow private float tickLength;
    @Shadow public float renderPartialTicks;
    @Shadow public float elapsedPartialTicks;
    @Shadow public int elapsedTicks;
    @Unique private long am$last;

    /** Keep vanilla's first delta and its paused-game transition. Carry sub-millisecond time into the next tick. */
    @Inject(method = "updateTimer", at = @At("RETURN"))
    private void am$precise(CallbackInfo ci) {
        if (!Feature.MSF_CLOCK.on()) { am$last = 0; return; }
        long now = System.nanoTime(), span = now - am$last;
        am$last = now;
        if (tickLength <= 0 || span <= 0 || span >= 250000000L) return;
        double previous = elapsedTicks + (double) renderPartialTicks - elapsedPartialTicks;
        double time = span / (1000000.0 * tickLength);
        if (Math.abs(time - elapsedPartialTicks) * tickLength > 4) return;
        elapsedPartialTicks = (float) time;
        double all = Math.max(0, previous + time);
        elapsedTicks = (int) all;
        renderPartialTicks = (float) (all - elapsedTicks);
    }
}
