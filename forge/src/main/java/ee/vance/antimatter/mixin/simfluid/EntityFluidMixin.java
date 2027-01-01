package ee.vance.antimatter.mixin.simfluid;

import ee.vance.antimatter.sim.FluidScan;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Forge collects all fluid types in a single pass. It skips air before testing
 * the predicate and leaves its height map alone if there is nothing to collect. */
@Mixin(Entity.class)
public abstract class EntityFluidMixin {
    @Inject(method = "updateFluidHeightAndDoFluidPushing(Ljava/util/function/Predicate;)V",
            at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;"),
            cancellable = true, require = 0)
    private void am$skip(Predicate<FluidState> filter, CallbackInfo ci) {
        if (FluidScan.dry((Entity) (Object) this)) ci.cancel();
    }
}
