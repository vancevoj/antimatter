package ee.vance.antimatter.mixin.mesher;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.minecraft.world.level.lighting.SkyLightSectionStorage$SkyDataLayerStorageMap")
public interface SkyMapAccess {
    @Accessor("currentLowestY")
    int antimatter$currentLowestY();

    @Accessor("topSections")
    Long2IntOpenHashMap antimatter$topSections();
}
