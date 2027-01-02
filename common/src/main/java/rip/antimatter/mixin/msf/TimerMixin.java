package rip.antimatter.mixin.msf;

import rip.antimatter.frame.PreciseTimer;
import net.minecraft.client.Timer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** The game's tick timer, fed with nanoseconds: whole ticks out, the rest kept. Its millisecond field stays current. */
@Mixin(Timer.class)
public abstract class TimerMixin implements PreciseTimer {
    @Shadow public float partialTick;
    @Shadow public float tickDelta;
    @Shadow private long lastMs;
    @Shadow @Final private float msPerTick;
    @Unique private double antimatter$lastMs = Double.NaN;
    @Unique private final rip.antimatter.frame.OtherClock antimatter$others = new rip.antimatter.frame.OtherClock();

    @Unique
    private double antimatter$last() {
        return Double.isNaN(antimatter$lastMs) || (long) antimatter$lastMs != lastMs ? lastMs : antimatter$lastMs;
    }

    @Override
    public boolean antimatter$wouldTick(long nanos) {
        return partialTick + (nanos / 1_000_000.0 - antimatter$last()) / msPerTick >= 1.0;
    }

    @Override
    public int antimatter$advance(long nanos, boolean advanceGameTime) {
        double now = nanos / 1_000_000.0, delta = (now - antimatter$others.counted(antimatter$lastMs, lastMs)) / msPerTick;
        if (antimatter$others.belongsToOthers()) rip.antimatter.core.Guard.disable(rip.antimatter.core.Feature.MSF_CLOCK, "another mod sets the game's clock");
        antimatter$lastMs = now;
        lastMs = (long) now;
        tickDelta = (float) delta;
        double sum = partialTick + delta;
        int ticks = (int) sum;
        partialTick = (float) (sum - ticks);
        return ticks;
    }
}
