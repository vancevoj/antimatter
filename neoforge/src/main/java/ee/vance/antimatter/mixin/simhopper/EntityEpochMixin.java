package ee.vance.antimatter.mixin.simhopper;

import ee.vance.antimatter.sim.HopperQuery;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.hopper: any entity move or removal on a server level moves the entity epoch. */
@Mixin(targets = "net.minecraft.world.level.entity.PersistentEntitySectionManager$Callback")
public abstract class EntityEpochMixin {
    @Inject(method = "onMove", at = @At("HEAD"))
    private void am$move(CallbackInfo ci) {
        HopperQuery.entityEpoch++;
    }

    @Inject(method = "onRemove", at = @At("HEAD"))
    private void am$remove(Entity.RemovalReason reason, CallbackInfo ci) {
        HopperQuery.entityEpoch++;
    }
}
