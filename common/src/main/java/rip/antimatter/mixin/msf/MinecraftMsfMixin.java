package rip.antimatter.mixin.msf;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.frame.FrameTimeline;
import rip.antimatter.frame.MotionClock;
import rip.antimatter.frame.PreciseTimer;
import rip.antimatter.probe.Probe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Timer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
public abstract class MinecraftMsfMixin {
    /** The frame's place between two ticks, taken on the present timeline in nanoseconds. */
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Timer;advanceTime(J)I"))
    private int antimatter$advanceTime(Timer timer, long millis, Operation<Integer> original) {
        long now = System.nanoTime();
        if (Feature.MSF_CLOCK.on()) {
            try {
                MotionClock.setVsync(Minecraft.getInstance().options.enableVsync().get());
                long t = MotionClock.sample(now);
                PreciseTimer precise = (PreciseTimer) timer;
                if (precise.antimatter$wouldTick(t)) t = MotionClock.shiftForTick(t, now);
                Probe.onSample(now, t);
                int ticks = precise.antimatter$advance(t, true);
                FrameTimeline.onTicks(ticks);
                return ticks;
            } catch (Throwable th) {
                Guard.fail(Feature.MSF_CLOCK, th);
            }
        }
        Probe.onSample(now, now);
        int ticks = original.call(timer, millis);
        FrameTimeline.onTicks(ticks);
        return ticks;
    }
}
