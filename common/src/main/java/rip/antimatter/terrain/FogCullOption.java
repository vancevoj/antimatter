package rip.antimatter.terrain;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

/** "Fog Culling: ON / OFF" in Video Settings (terrain.fogCull, on by default). */
public final class FogCullOption {
    private FogCullOption() {
    }

    public static OptionInstance<Boolean> option() {
        return OptionInstance.createBoolean(
                "antimatter.options.fogCull",
                OptionInstance.cachedConstantTooltip(Component.translatable("antimatter.options.fogCull.tooltip")),
                Config.fileValue(Feature.TERRAIN_FOG_CULL),
                value -> Config.setFeature(Feature.TERRAIN_FOG_CULL, value));
    }
}
