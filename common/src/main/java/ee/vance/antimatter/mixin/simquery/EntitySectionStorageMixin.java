package ee.vance.antimatter.mixin.simquery;

import ee.vance.antimatter.sim.EntityQuery;
import ee.vance.antimatter.sim.SectionIndex;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Entity box queries without the per-query lambda and per-section iterators (sim.entityQuery). */
@Mixin(EntitySectionStorage.class)
public abstract class EntitySectionStorageMixin<T extends EntityAccess> {
    @Shadow
    @Final
    private Long2ObjectMap<EntitySection<T>> sections;
    @Shadow
    @Final
    private LongSortedSet sectionIds;

    @Inject(method = "getEntities(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)V",
            at = @At("HEAD"), cancellable = true)
    private void am$get(AABB bounds, AbortableIterationConsumer<T> consumer, CallbackInfo ci) {
        if (EntityQuery.ready()) {
            SectionIndex index = SectionIndex.begin(this);
            try {
                EntityQuery.storage(this.sections, this.sectionIds, index, bounds, consumer);
            } finally {
                if (index != null) index.end();
            }
            ci.cancel();
        }
    }

    @Inject(method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)V",
            at = @At("HEAD"), cancellable = true)
    private <U extends T> void am$getTyped(EntityTypeTest<T, U> test, AABB bounds, AbortableIterationConsumer<U> consumer, CallbackInfo ci) {
        if (EntityQuery.ready()) {
            SectionIndex index = SectionIndex.begin(this);
            try {
                EntityQuery.storageTyped(this.sections, this.sectionIds, index, test, bounds, consumer);
            } finally {
                if (index != null) index.end();
            }
            ci.cancel();
        }
    }
}
