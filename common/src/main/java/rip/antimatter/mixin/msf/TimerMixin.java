package rip.antimatter.mixin.msf;

import rip.antimatter.frame.PreciseTimer;
import it.unimi.dsi.fastutil.floats.FloatUnaryOperator;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** The game's sums with parts of a millisecond. Its own fields stay up to date, so its own way can go on at any time. */
@Mixin(DeltaTracker.Timer.class)
abstract class TimerMixin implements PreciseTimer {
    @Shadow private float deltaTicks;
    @Shadow private float deltaTickResidual;
    @Shadow private float realtimeDeltaTicks;
    @Shadow private long lastMs;
    @Shadow private long lastUiMs;
    @Shadow @Final private float msPerTick;
    @Shadow @Final private FloatUnaryOperator targetMsptProvider;
    @Unique private double antimatter$lastMs = Double.NaN;
    @Unique private final rip.antimatter.frame.OtherClock antimatter$others = new rip.antimatter.frame.OtherClock();
    @Unique private double antimatter$lastUiMs = Double.NaN;

    /** The exact time behind the game's whole milliseconds; those alone when somebody else has set them. */
    @Unique
    private static double antimatter$exact(double mine, long theirs) {
        return Math.floor(mine) == theirs ? mine : theirs;
    }

    @Override
    public boolean antimatter$wouldTick(long nanos) {
        double delta = (nanos / 1e6 - antimatter$exact(antimatter$lastMs, lastMs)) / targetMsptProvider.apply(msPerTick);
        return deltaTickResidual + delta >= 1.0;
    }

    @Override
    public int antimatter$game(long nanos) {
        double now = nanos / 1e6;
        double delta = (now - antimatter$others.counted(antimatter$lastMs, lastMs)) / targetMsptProvider.apply(msPerTick);
        if (antimatter$others.belongsToOthers()) rip.antimatter.core.Guard.disable(rip.antimatter.core.Feature.MSF_CLOCK, "another mod sets the game's clock");
        antimatter$lastMs = now;
        lastMs = (long) Math.floor(now);
        deltaTicks = (float) delta;
        double residual = deltaTickResidual + delta;
        int ticks = (int) residual;
        // A float just below one would round up to one: a picture past the next tick.
        deltaTickResidual = Math.min((float) (residual - ticks), Math.nextDown(1.0F));
        return ticks;
    }

    @Override
    public void antimatter$real(long nanos) {
        double now = nanos / 1e6;
        realtimeDeltaTicks = (float) ((now - antimatter$exact(antimatter$lastUiMs, lastUiMs)) / msPerTick);
        antimatter$lastUiMs = now;
        lastUiMs = (long) Math.floor(now);
    }
}
