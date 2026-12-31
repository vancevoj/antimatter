package ee.vance.antimatter.mixin.simcollide;

import ee.vance.antimatter.sim.Collide;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** sim.collide: movement collisions with full blocks computed without shape objects; vanilla body kept as fallback. */
@Mixin(Entity.class)
public abstract class EntityCollideMixin {
    @Inject(method = "collide", at = @At("HEAD"), cancellable = true)
    private void am$collide(Vec3 vec, CallbackInfoReturnable<Vec3> cir) {
        if (Collide.ready()) {
            Vec3 r = Collide.collide((Entity) (Object) this, vec);
            if (r != null) {
                cir.setReturnValue(r);
            }
        }
    }
}
