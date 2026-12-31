package ee.vance.antimatter.mixin.lightengine;

import net.minecraft.world.level.lighting.BlockLightEngine;
import org.spongepowered.asm.mixin.Mixin;

/** No change: lets the plugin see which other mods change the block light engine (light.engine.block steps aside). */
@Mixin(BlockLightEngine.class)
public abstract class BlockEngineCheck {
}
