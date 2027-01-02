package rip.antimatter.mixin.simquery;

import rip.antimatter.sim.EntityQuery;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.AbortableIterationConsumer.Continuation;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Direct callers of a section walk (vanilla only calls it from EntitySectionStorage, which is handled one level up;
 * mods may call it directly). The vanilla body stays in place and runs whenever the fast path is off.
 */
@Mixin(EntitySection.class)
public abstract class EntitySectionMixin<T extends EntityAccess> {
    @Inject(method = "getEntities(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/AbortableIterationConsumer$Continuation;",
            at = @At("HEAD"), cancellable = true)
    private void am$walk(AABB bounds, AbortableIterationConsumer<T> consumer, CallbackInfoReturnable<Continuation> cir) {
        if (EntityQuery.ready()) {
            cir.setReturnValue(EntityQuery.section((EntitySection<T>) (Object) this, bounds, consumer));
        }
    }

    @Inject(method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/AbortableIterationConsumer$Continuation;",
            at = @At("HEAD"), cancellable = true)
    private <U extends T> void am$walkTyped(EntityTypeTest<T, U> test, AABB bounds, AbortableIterationConsumer<? super U> consumer,
                                            CallbackInfoReturnable<Continuation> cir) {
        if (EntityQuery.ready()) {
            cir.setReturnValue(EntityQuery.sectionTyped((EntitySection<T>) (Object) this, test, bounds, consumer));
        }
    }
}
