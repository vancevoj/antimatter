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

/** sim.hopper: the container entity query over a box just found free of containers is empty. */
@Mixin(HopperBlockEntity.class)
public abstract class HopperContainerMixin {
    @WrapOperation(method = "getContainerAt(Lnet/minecraft/world/level/Level;DDD)Lnet/minecraft/world/Container;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> am$containers(Level level, Entity except, AABB box, Predicate<? super Entity> predicate, Operation<List<Entity>> original) {
        if (except != null || predicate != net.minecraft.world.entity.EntitySelector.CONTAINER_ENTITY_SELECTOR
                || level.isClientSide || level.getServer() == null || !level.getServer().isSameThread() || !HopperQuery.ready())
            return original.call(level, except, box, predicate);
        if (HopperQuery.knownEmpty(level, box)) return List.of();
        long before = HopperQuery.entityEpoch;
        List<Entity> answer = original.call(level, except, box, predicate);
        if (answer.isEmpty() && before == HopperQuery.entityEpoch) HopperQuery.empty(level, box);
        return answer;
    }
}
