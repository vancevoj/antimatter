package ee.vance.antimatter.mixin.simstats;

import ee.vance.antimatter.sim.ChunkTick;
import net.minecraft.world.ticks.LevelTicks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.stats: time spent running scheduled block and fluid ticks. */
@Mixin(LevelTicks.class)
public abstract class LevelTicksPhaseMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void am$start(CallbackInfo ci) {
        ChunkTick.ticksPhaseStart();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void am$end(CallbackInfo ci) {
        ChunkTick.ticksPhaseEnd();
    }
}
