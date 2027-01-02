package rip.antimatter.mixin.msf;

import rip.antimatter.frame.PreciseTimer;
import it.unimi.dsi.fastutil.floats.FloatUnaryOperator;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * Vanilla's tick timer, fed with nanoseconds. Same semantics as advanceTime(long ms, boolean): real-time delta for
 * the UI, game delta scaled by the tick rate manager, integer ticks out, residual kept. The long millisecond fields
 * stay updated so anything that reads them, or a fallback to vanilla, sees consistent values.
 */
@Mixin(DeltaTracker.Timer.class)
public abstract class TimerMixin implements PreciseTimer {
    @Shadow private float deltaTicks;
    @Shadow private float deltaTickResidual;
    @Shadow private float realtimeDeltaTicks;
    @Shadow private long lastMs;
    @Shadow private long lastUiMs;
    @Shadow @Final private float msPerTick;
    @Shadow @Final private FloatUnaryOperator targetMsptProvider;

    @Unique private double antimatter$lastMs = Double.NaN;
    @Unique private double antimatter$lastUiMs = Double.NaN;
    @Unique private final rip.antimatter.frame.OtherClock antimatter$others = new rip.antimatter.frame.OtherClock();

    @Override
    public boolean antimatter$wouldTick(long sampleNanos) {
        double now = sampleNanos / 1_000_000.0;
        double last = Double.isNaN(this.antimatter$lastMs) || (long) this.antimatter$lastMs != this.lastMs ? this.lastMs : this.antimatter$lastMs;
        double delta = (now - last) / this.targetMsptProvider.apply(this.msPerTick);
        return this.deltaTickResidual + delta >= 1.0;
    }

    @Override
    public int antimatter$advance(long sampleNanos, boolean advanceGameTime) {
        double now = sampleNanos / 1_000_000.0;
        // Continue from wherever the millisecond clock left off (first call, or after a vanilla fallback).
        if (Double.isNaN(this.antimatter$lastUiMs) || (long) this.antimatter$lastUiMs != this.lastUiMs) {
            this.antimatter$lastUiMs = this.lastUiMs;
        }
        this.antimatter$lastMs = this.antimatter$others.counted(this.antimatter$lastMs, this.lastMs);
        if (this.antimatter$others.belongsToOthers()) rip.antimatter.core.Guard.disable(rip.antimatter.core.Feature.MSF_CLOCK, "another mod sets the game's clock");
        this.realtimeDeltaTicks = (float) ((now - this.antimatter$lastUiMs) / this.msPerTick);
        this.antimatter$lastUiMs = now;
        this.lastUiMs = (long) now;
        if (!advanceGameTime) {
            return 0;
        }
        double delta = (now - this.antimatter$lastMs) / this.targetMsptProvider.apply(this.msPerTick);
        this.deltaTicks = (float) delta;
        this.antimatter$lastMs = now;
        this.lastMs = (long) now;
        double residual = this.deltaTickResidual + delta;
        int ticks = (int) residual;
        this.deltaTickResidual = (float) (residual - ticks);
        return ticks;
    }
}
