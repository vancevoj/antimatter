package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.util.Timer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Timer.class)
abstract class MotionClock {
    @Shadow float ticksPerSecond;
    @Shadow public float timerSpeed;
    @Shadow public float renderPartialTicks;
    @Shadow public float elapsedPartialTicks;
    @Shadow public int elapsedTicks;
    @Unique private long am$last;

    @Unique private float am$partial;

    @Inject(method = "updateTimer", at = @At("HEAD"))
    private void am$begin(CallbackInfo ci) { am$partial = elapsedPartialTicks; }

    /** Keep vanilla's first delta and its paused-game transition. Carry sub-millisecond time into the next tick. */
    @Inject(method = "updateTimer", at = @At("RETURN"))
    private void am$precise(CallbackInfo ci) {
        if (!Feature.MSF_CLOCK.on()) { am$last = 0; return; }
        long now = System.nanoTime(), span = now - am$last;
        am$last = now;
        if (span <= 0 || span >= 250000000L || timerSpeed <= 0 || ticksPerSecond <= 0) return;
        double time = span * 1.0e-9 * timerSpeed * ticksPerSecond;
        double vanilla = elapsedTicks + (double) elapsedPartialTicks - am$partial;
        if (Math.abs(time - vanilla) > .004 * timerSpeed * ticksPerSecond) return;
        double total = am$partial + time;
        elapsedTicks = Math.min(10, (int) total);
        renderPartialTicks = elapsedPartialTicks = (float) (total - (int) total);
    }
}
