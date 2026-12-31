package ee.vance.antimatter.mixin.simstats;

import ee.vance.antimatter.sim.SimStats;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.stats: time spent in the block entity phase of server levels. */
@Mixin(Level.class)
public abstract class LevelBePhaseMixin {
    @Inject(method = "tickBlockEntities", at = @At("HEAD"))
    private void am$start(CallbackInfo ci) {
        if (!((Level) (Object) this).isClientSide()) {
            SimStats.bePhaseStart();
        }
    }

    @Inject(method = "tickBlockEntities", at = @At("RETURN"))
    private void am$end(CallbackInfo ci) {
        if (!((Level) (Object) this).isClientSide()) {
            SimStats.bePhaseEnd();
        }
    }
}
