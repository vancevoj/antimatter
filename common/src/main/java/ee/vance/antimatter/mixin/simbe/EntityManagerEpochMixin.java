package ee.vance.antimatter.mixin.simbe;

import ee.vance.antimatter.sim.BeDispatch;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** sim.beDispatch: the only writers of the entity manager's chunk load statuses. */
@Mixin(PersistentEntitySectionManager.class)
public abstract class EntityManagerEpochMixin {
    @Inject(method = "requestChunkLoad", at = @At("HEAD"))
    private void am$load(long chunk, CallbackInfo ci) {
        BeDispatch.epoch++;
    }

    @Inject(method = "processChunkUnload", at = @At("HEAD"))
    private void am$unload(long chunk, CallbackInfoReturnable<Boolean> cir) {
        BeDispatch.epoch++;
    }

    @Inject(method = "processPendingLoads", at = @At("HEAD"))
    private void am$pending(CallbackInfo ci) {
        BeDispatch.epoch++;
    }
}
