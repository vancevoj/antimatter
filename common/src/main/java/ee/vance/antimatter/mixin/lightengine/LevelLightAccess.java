package ee.vance.antimatter.mixin.lightengine;

import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.lighting.LightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The block and sky engines of a level's light engine (either may be null). */
@Mixin(LevelLightEngine.class)
public interface LevelLightAccess {
    @Accessor("blockEngine")
    LightEngine<?, ?> antimatter$blockEngine();

    @Accessor("skyEngine")
    LightEngine<?, ?> antimatter$skyEngine();
}
