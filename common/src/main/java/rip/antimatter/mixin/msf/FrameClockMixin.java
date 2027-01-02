package rip.antimatter.mixin.msf;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.frame.FrameTimeline;
import rip.antimatter.frame.MotionClock;
import rip.antimatter.frame.PreciseTimer;
import rip.antimatter.probe.Probe;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The moment a frame shows comes from MotionClock, in nanoseconds; the game takes the whole millisecond a frame began in. */
@Mixin(Minecraft.class)
abstract class FrameClockMixin {
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/DeltaTracker$Timer;advanceTime(JZ)I"))
    private int antimatter$time(DeltaTracker.Timer timer, long millis, boolean game, Operation<Integer> original) {
        long now = System.nanoTime();
        int ticks = -1;
        if (Feature.MSF_CLOCK.on()) {
            try {
                PreciseTimer precise = (PreciseTimer) timer;
                long t = MotionClock.sample(now, ((Minecraft) (Object) this).options.enableVsync().get());
                if (game && precise.antimatter$wouldTick(MotionClock.gameTime(t))) t = MotionClock.withTick(t);
                Probe.onSample(now, t);
                precise.antimatter$real(MotionClock.gameTime(t));
                ticks = game ? precise.antimatter$game(MotionClock.gameTime(t)) : 0;
            } catch (Throwable e) {
                Guard.fail(Feature.MSF_CLOCK, e);
            }
        } else {
            Probe.onSample(now, now / 1_000_000L * 1_000_000L);
        }
        if (ticks < 0) ticks = original.call(timer, millis, game);
        FrameTimeline.onTicks(ticks);
        MotionClock.ticks(ticks);
        MotionClock.used();
        return ticks;
    }
}
