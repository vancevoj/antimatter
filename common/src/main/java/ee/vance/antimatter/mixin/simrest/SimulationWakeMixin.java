package ee.vance.antimatter.mixin.simrest;

import ee.vance.antimatter.sim.TickRest;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.SimulationChunkTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.tickRest: a chunk whose simulation level lets blocks tick is due again. */
@Mixin(SimulationChunkTracker.class)
public abstract class SimulationWakeMixin implements TickRest.Tracker {
    @Unique private TickRest.Table am$blocks;
    @Unique private TickRest.Table am$fluids;

    @Override
    public void am$tables(TickRest.Table blocks, TickRest.Table fluids) {
        this.am$blocks = blocks;
        this.am$fluids = fluids;
    }

    @Inject(method = "setLevel", at = @At("RETURN"))
    private void am$level(long chunk, int level, CallbackInfo ci) {
        if (this.am$blocks != null && ChunkLevel.isBlockTicking(level)) {
            this.am$blocks.am$wake(chunk);
            this.am$fluids.am$wake(chunk);
        }
    }
}
