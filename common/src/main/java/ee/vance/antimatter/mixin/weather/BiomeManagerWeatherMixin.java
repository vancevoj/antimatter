package ee.vance.antimatter.mixin.weather;

import ee.vance.antimatter.fx.WeatherCache;
import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Records which noise cell vanilla's fuzzed lookup picked (only while the weather cache asks). Three argument taps that
 * hand each coordinate back unchanged: no boxing and no argument array on this hot path (world generation and meshing
 * call {@code getBiome} millions of times; a wrapped call cost an Object[] and boxed coordinates each time).
 */
@Mixin(BiomeManager.class)
public abstract class BiomeManagerWeatherMixin {
    private static final String GET_NOISE_BIOME = "Lnet/minecraft/world/level/biome/BiomeManager$NoiseBiomeSource;getNoiseBiome(III)Lnet/minecraft/core/Holder;";

    @ModifyArg(method = "getBiome", at = @At(value = "INVOKE", target = GET_NOISE_BIOME), index = 0)
    private int antimatter$weatherCellX(int x) {
        WeatherCache.recordX(x);
        return x;
    }

    @ModifyArg(method = "getBiome", at = @At(value = "INVOKE", target = GET_NOISE_BIOME), index = 1)
    private int antimatter$weatherCellY(int y) {
        WeatherCache.recordY(y);
        return y;
    }

    @ModifyArg(method = "getBiome", at = @At(value = "INVOKE", target = GET_NOISE_BIOME), index = 2)
    private int antimatter$weatherCellZ(int z) {
        if (WeatherCache.recordingNow()) {
            WeatherCache.recordZ(z, ((BiomeManagerSourceAccess) this).antimatter$source());
        }
        return z;
    }
}
