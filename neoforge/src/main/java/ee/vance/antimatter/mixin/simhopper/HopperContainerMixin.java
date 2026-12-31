package ee.vance.antimatter.mixin.simhopper;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.sim.HopperQuery;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Predicate;

/** sim.hopper: the container entity query over a box just found free of living entities is empty. */
@Mixin(HopperBlockEntity.class)
public abstract class HopperContainerMixin {
    @WrapOperation(method = "getEntityContainer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> am$containers(Level level, Entity except, AABB box, Predicate<? super Entity> predicate, Operation<List<Entity>> original) {
        // Living container entities are a subset of living entities.
        if (except == null && HopperQuery.ready() && HopperQuery.knownEmpty(level, box)) {
            return List.of();
        }
        return original.call(level, except, box, predicate);
    }
}
