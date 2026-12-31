package ee.vance.antimatter.mixin.simcollide;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.sim.Collide;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** sim.collide: the per tick free-space test of every item entity. */
@Mixin(ItemEntity.class)
public abstract class ItemEntityCollideMixin {
    @WrapOperation(method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;noCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Z"))
    private boolean am$free(Level level, Entity entity, AABB box, Operation<Boolean> original) {
        if (Collide.ready()) {
            int r = Collide.noCollision(level, entity, box);
            if (r >= 0) {
                return r == 1;
            }
        }
        return original.call(level, entity, box);
    }
}
