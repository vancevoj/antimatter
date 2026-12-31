package ee.vance.antimatter.mixin.weather;

import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The noise biome source a weather cell is read through. */
@Mixin(BiomeManager.class)
public interface BiomeManagerSourceAccess {
    @Accessor("noiseBiomeSource")
    BiomeManager.NoiseBiomeSource antimatter$source();
}
