package ee.vance.antimatter.mixin.simcollide;

import ee.vance.antimatter.sim.Collide;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;

/**
 * sim.collide: each entity section also keeps the entities whose class can be collided with (overrides
 * {@code canBeCollidedWith}), in the same relative order as the section's own list, so collision queries do not walk
 * item piles and mob crowds.
 */
@Mixin(EntitySection.class)
public abstract class EntitySectionCollidableMixin<T extends EntityAccess> implements Collide.Collidables {
    @Unique
    private ArrayList<Entity> am$collidable;

    @Override
    public ArrayList<Entity> am$collidable() {
        return this.am$collidable;
    }

    @Inject(method = "add", at = @At("TAIL"))
    private void am$add(T entity, CallbackInfo ci) {
        if (entity instanceof Entity e && Collide.collidableClass(e)) {
            if (this.am$collidable == null) {
                this.am$collidable = new ArrayList<>(2);
            }
            this.am$collidable.add(e);
        }
    }

    @Inject(method = "remove", at = @At("RETURN"))
    private void am$remove(T entity, CallbackInfoReturnable<Boolean> cir) {
        if (this.am$collidable != null && entity instanceof Entity e && cir.getReturnValue()) {
            this.am$collidable.remove(e);
        }
    }
}
