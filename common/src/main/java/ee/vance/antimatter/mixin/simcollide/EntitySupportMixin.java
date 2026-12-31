package ee.vance.antimatter.mixin.simcollide;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.sim.Collide;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

/**
 * sim.collide at the hot call sites of the other block collision queries: the supporting block search every entity
 * on the ground runs every tick, and the free-space test. The query itself is untouched (wrapped at the call), so any
 * other mod's change to it still runs whenever the fast path is off.
 */
@Mixin(Entity.class)
public abstract class EntitySupportMixin {
    @WrapOperation(method = "checkSupportingBlock",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;findSupportingBlock(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/Optional;"))
    private Optional<BlockPos> am$support(Level level, Entity entity, AABB box, Operation<Optional<BlockPos>> original) {
        if (Collide.ready()) {
            Optional<BlockPos> r = Collide.findSupportingBlock(level, entity, box);
            if (r != null) {
                return r;
            }
        }
        return original.call(level, entity, box);
    }

    @WrapOperation(method = "isFree(Lnet/minecraft/world/phys/AABB;)Z",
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
