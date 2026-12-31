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

@Mixin(Minecraft.class)
public abstract class MinecraftMsfMixin {
    /** {@code timer.advanceTime(Util.getMillis(), renderLevel)} in runTick: sample motion on the present timeline in ns. */
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/DeltaTracker$Timer;advanceTime(JZ)I"))
    private int antimatter$advanceTime(DeltaTracker.Timer timer, long millis, boolean advanceGameTime, Operation<Integer> original) {
        long now = System.nanoTime();
        if (Feature.MSF_CLOCK.on()) {
            try {
                MotionClock.setVsync(Minecraft.getInstance().options.enableVsync().get());
                long t = MotionClock.sample(now);
                PreciseTimer precise = (PreciseTimer) timer;
                if (advanceGameTime && precise.antimatter$wouldTick(t)) {
                    t = MotionClock.shiftForTick(t, now);
                }
                Probe.onSample(now, t);
                int ticks = precise.antimatter$advance(t, advanceGameTime);
                FrameTimeline.onTicks(ticks);
                return ticks;
            } catch (Throwable th) {
                Guard.fail(Feature.MSF_CLOCK, th);
            }
        }
        Probe.onSample(now, now);
        int ticks = original.call(timer, millis, advanceGameTime);
        FrameTimeline.onTicks(ticks);
        return ticks;
    }
}
