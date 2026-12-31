package ee.vance.antimatter.mixin.simhopper;

import ee.vance.antimatter.sim.HopperQuery;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** sim.hopper: entities added to a server level move the entity epoch. */
@Mixin(PersistentEntitySectionManager.class)
public abstract class EntityAddEpochMixin {
    @Inject(method = "addEntity(Lnet/minecraft/world/level/entity/EntityAccess;Z)Z", at = @At("HEAD"))
    private void am$add(EntityAccess entity, boolean worldGen, CallbackInfoReturnable<Boolean> cir) {
        HopperQuery.entityEpoch++;
    }

    @Inject(method = "updateChunkStatus(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/entity/Visibility;)V", at = @At("HEAD"))
    private void am$visibility(net.minecraft.world.level.ChunkPos pos, net.minecraft.world.level.entity.Visibility v, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        HopperQuery.entityEpoch++;
    }
}
