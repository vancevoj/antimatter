package ee.vance.antimatter.mixin.distantland;

import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The number every client is told about a world's seed: distant land keeps the worlds apart with it. */
@Mixin(BiomeManager.class)
public interface LandSeedAccess {
    @Accessor("biomeZoomSeed")
    long antimatter$seed();
}
