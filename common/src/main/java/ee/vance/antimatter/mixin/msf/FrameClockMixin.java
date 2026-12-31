package ee.vance.antimatter.mixin.msf;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.frame.FrameTimeline;
import ee.vance.antimatter.frame.MotionClock;
import ee.vance.antimatter.frame.PreciseTimer;
import ee.vance.antimatter.probe.Probe;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The moment a frame shows comes from MotionClock, in nanoseconds; the game takes the whole millisecond a frame began in. */
@Mixin(Minecraft.class)
abstract class FrameClockMixin {
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/DeltaTracker$Timer;advanceGameTime(J)I"))
    private int antimatter$gameTime(DeltaTracker.Timer timer, long millis, Operation<Integer> original) {
        long now = System.nanoTime();
        int ticks = -1;
        if (Feature.MSF_CLOCK.on()) {
            try {
                PreciseTimer precise = (PreciseTimer) timer;
                long t = MotionClock.sample(now, ((Minecraft) (Object) this).options.enableVsync().get());
                if (precise.antimatter$wouldTick(MotionClock.gameTime(t))) t = MotionClock.withTick(t);
                Probe.onSample(now, t);
                ticks = precise.antimatter$game(MotionClock.gameTime(t));
            } catch (Throwable e) {
                Guard.fail(Feature.MSF_CLOCK, e);
            }
        } else {
            Probe.onSample(now, now / 1_000_000L * 1_000_000L);
        }
        if (ticks < 0) ticks = original.call(timer, millis);
        FrameTimeline.onTicks(ticks);
        MotionClock.ticks(ticks);
        return ticks;
    }

    @WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/DeltaTracker$Timer;advanceRealTime(J)V"))
    private void antimatter$realTime(DeltaTracker.Timer timer, long millis, Operation<Void> original) {
        if (Feature.MSF_CLOCK.on() && MotionClock.fresh()) ((PreciseTimer) timer).antimatter$real(MotionClock.gameTime(MotionClock.lastSample()));
        else original.call(timer, millis);
        MotionClock.used();
    }
}
