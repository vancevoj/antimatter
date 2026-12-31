package ee.vance.antimatter.mixin.siminside;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.sim.InsideBlocks;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** sim.sectionMask: the game skips an entity's water scan where no section around it holds a fluid; here also where no layer does. */
@Mixin(EntityFluidInteraction.class)
public abstract class EntityFluidMixin {
    @WrapOperation(method = "update(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Z", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityFluidInteraction;hasFluidAndLoaded(Lnet/minecraft/world/level/Level;IIIIII)Z"))
    private boolean am$layers(Level level, int x0, int y0, int z0, int x1, int y1, int z1, Operation<Boolean> original) {
        return original.call(level, x0, y0, z0, x1, y1, z1) && !InsideBlocks.noFluid(level, x0, y0, z0, x1, y1, z1);
    }
}
