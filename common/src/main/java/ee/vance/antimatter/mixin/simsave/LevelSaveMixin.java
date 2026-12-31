package ee.vance.antimatter.mixin.simsave;

import ee.vance.antimatter.sim.EagerSave;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.eagerSave: the spread save of entities stops while saving is switched off (/save-off). */
@Mixin(ServerLevel.class)
public abstract class LevelSaveMixin {
    @Shadow @Final private PersistentEntitySectionManager<Entity> entityManager;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void am$saving(CallbackInfo ci) {
        ((EagerSave.Entities) this.entityManager).am$paused(((ServerLevel) (Object) this)::noSave);
    }
}
