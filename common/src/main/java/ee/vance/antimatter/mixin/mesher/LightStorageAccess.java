package ee.vance.antimatter.mixin.mesher;

import net.minecraft.world.level.lighting.DataLayerStorageMap;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LayerLightSectionStorage.class)
public interface LightStorageAccess {
    /** The map the light engine's own reads use (getLightValue), swapped in by the game thread. */
    @Accessor("visibleSectionData")
    DataLayerStorageMap<?> antimatter$visible();
}
