package ee.vance.antimatter.mixin.lightengine;

import net.minecraft.world.level.lighting.DataLayerStorageMap;
import org.spongepowered.asm.mixin.Mixin;

/** No change: lets the plugin see whether another mod changes how light layers are looked up (the engine steps aside). */
@Mixin(DataLayerStorageMap.class)
public abstract class LayerMapCheck {
}
