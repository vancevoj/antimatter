package ee.vance.antimatter.mixin.lightengine;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.lighting.DataLayerStorageMap;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Vanilla's published light data and its bookkeeping, read and written by the new engine as vanilla does. */
@Mixin(LayerLightSectionStorage.class)
public interface StorageAccess {
    @Accessor("updatingSectionData")
    DataLayerStorageMap<?> antimatter$updating();

    @Accessor("visibleSectionData")
    DataLayerStorageMap<?> antimatter$visible();

    @Accessor("toRemove")
    LongSet antimatter$removing();

    @Accessor("queuedSections")
    it.unimi.dsi.fastutil.longs.Long2ObjectMap<net.minecraft.world.level.chunk.DataLayer> antimatter$queued();

    @Accessor("changedSections")
    LongSet antimatter$changed();

    @Accessor("sectionsAffectedByLightUpdates")
    LongSet antimatter$affected();

    @Accessor("columnsWithSources")
    LongSet antimatter$lightColumns();

    @Invoker("getDataLayerToWrite")
    net.minecraft.world.level.chunk.DataLayer antimatter$getDataLayerToWrite(long sectionPos);

    @Invoker("setLightEnabled")
    void antimatter$setLightEnabled(long sectionPos, boolean lightEnabled);

    @Invoker("getStoredLevel")
    int antimatter$getStoredLevel(long pos);

    @Invoker("markNewInconsistencies")
    void antimatter$markNewInconsistencies(LightEngine<?, ?> engine);

    @Invoker("swapSectionMap")
    void antimatter$swapSectionMap();
}
