package ee.vance.antimatter.mixin.lightsnap;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.light.LightMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.DataLayerStorageMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * light.snapshots: a light storage's fresh section map becomes a {@link LightMaps.Journal}, whose clone (vanilla's
 * publish in {@code copy}) is a cheap {@link LightMaps.Snapshot}. Published copies pass through unchanged.
 */
@Mixin(DataLayerStorageMap.class)
public abstract class LayerMapSnapMixin {
    @ModifyVariable(method = "<init>", at = @At(value = "LOAD", ordinal = 0), argsOnly = true)
    private Long2ObjectOpenHashMap<DataLayer> antimatter$working(Long2ObjectOpenHashMap<DataLayer> map) {
        try {
            return LightMaps.working(map);
        } catch (Throwable t) {
            Guard.fail(Feature.LIGHT_SNAPSHOTS, t);
            return map;
        }
    }
}
