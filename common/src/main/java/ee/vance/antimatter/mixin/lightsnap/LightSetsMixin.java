package ee.vance.antimatter.mixin.lightsnap;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.world.level.chunk.DataLayer;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A light run walks and empties the whole table of these sets, and a table never gets smaller by itself: after joining
 * a world (tens of thousands of sections in one run) every later run, one for each arriving chunk, went through a
 * megabyte of empty places. Emptied sets go back to a small table here.
 */
@Mixin(LayerLightSectionStorage.class)
abstract class LightSetsMixin {
    @Shadow @Final protected LongSet changedSections;
    @Shadow @Final protected LongSet sectionsAffectedByLightUpdates;
    @Shadow @Final private LongSet toRemove;
    @Shadow @Final protected Long2ObjectMap<DataLayer> queuedSections;

    // The synchronized map locks getDataLayerData's lookup, but fastIterator removes directly
    // from the backing table. A reader must not see an intermediate key shift or resize.
    @WrapOperation(method = "markNewInconsistencies", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/ObjectIterator;remove()V"), require = 1)
    private void antimatter$removeQueued(ObjectIterator<?> iterator, Operation<Void> original) {
        if (!Feature.LIGHT_SNAPSHOTS.on()) {
            original.call(iterator);
            return;
        }
        synchronized (this.queuedSections) {
            original.call(iterator);
        }
    }

    @Inject(method = "swapSectionMap", at = @At("RETURN"))
    private void antimatter$published(CallbackInfo ci) {
        antimatter$small(changedSections);
        antimatter$small(sectionsAffectedByLightUpdates);
    }

    @Inject(method = "markNewInconsistencies", at = @At("RETURN"))
    private void antimatter$removed(CallbackInfo ci) {
        antimatter$small(toRemove);
    }

    @Unique
    private static void antimatter$small(LongSet set) {
        if (set instanceof LongOpenHashSet s && s.isEmpty() && Feature.LIGHT_SNAPSHOTS.on()) s.trim(700);
    }
}
