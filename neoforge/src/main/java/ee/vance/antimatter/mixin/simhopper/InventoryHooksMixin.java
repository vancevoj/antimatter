package ee.vance.antimatter.mixin.simhopper;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.sim.HopperQuery;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.items.VanillaInventoryCodeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Predicate;

/** sim.hopper: remember when NeoForge's hopper lookup found no living entity in the box. */
@Mixin(VanillaInventoryCodeHooks.class)
public abstract class InventoryHooksMixin {
    @WrapOperation(method = "getItemHandlerAt",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> am$living(Level level, Entity except, AABB box, Predicate<? super Entity> predicate, Operation<List<Entity>> original) {
        List<Entity> list = original.call(level, except, box, predicate);
        if (except == null && predicate == EntitySelector.ENTITY_STILL_ALIVE && list.isEmpty() && !level.isClientSide && HopperQuery.ready()) {
            HopperQuery.noLivingEntities(level, box);
        }
        return list;
    }
}
