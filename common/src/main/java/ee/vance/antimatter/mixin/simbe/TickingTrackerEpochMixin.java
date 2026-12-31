package ee.vance.antimatter.mixin.simbe;

import ee.vance.antimatter.sim.BeDispatch;
import net.minecraft.server.level.SimulationChunkTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.beDispatch: a chunk's ticking level changed, so remembered chunk answers are stale. */
@Mixin(SimulationChunkTracker.class)
public abstract class TickingTrackerEpochMixin {
    @Inject(method = "setLevel", at = @At("HEAD"))
    private void am$epoch(long chunkPos, int level, CallbackInfo ci) {
        BeDispatch.epoch++;
    }
}
