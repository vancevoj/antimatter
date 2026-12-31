package ee.vance.antimatter.mixin.weather;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.fx.WeatherCache;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Rain and snow columns read their biome and precipitation from kept results (see {@link WeatherCache}). */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererWeatherMixin {
    @WrapOperation(method = "renderSnowAndRain", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getBiome(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;"))
    private Holder<Biome> antimatter$weatherBiome(Level level, BlockPos pos, Operation<Holder<Biome>> original) {
        try {
            return WeatherCache.biome(level, pos, () -> original.call(level, pos));
        } catch (Throwable t) {
            Guard.fail(Feature.WEATHER_CACHE, t);
            return original.call(level, pos);
        }
    }

    @WrapOperation(method = "renderSnowAndRain", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/biome/Biome$Precipitation;"))
    private Biome.Precipitation antimatter$weatherPrecip(Biome biome, BlockPos pos, Operation<Biome.Precipitation> original) {
        try {
            return WeatherCache.precipitation(biome, pos, () -> original.call(biome, pos));
        } catch (Throwable t) {
            Guard.fail(Feature.WEATHER_CACHE, t);
            return original.call(biome, pos);
        }
    }
}
