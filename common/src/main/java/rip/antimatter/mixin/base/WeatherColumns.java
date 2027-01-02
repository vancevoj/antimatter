package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;

@Mixin(EntityRenderer.class)
abstract class WeatherColumns {
    @Unique private final Biome[] am$biomes=new Biome[1024];
    @Unique private final long[] am$columns=new long[1024];
    @Unique private final float[] am$rain=new float[1024];

    @Redirect(method={"renderRainSnow","addRainParticles"},at=@At(value="INVOKE",
            target="Lnet/minecraft/world/biome/Biome;getTemperature(Lnet/minecraft/util/math/BlockPos;)F"),require=0)
    private float am$temperature(Biome biome,BlockPos pos) {
        if (!Feature.WEATHER_CACHE.on()) return biome.getTemperature(pos);
        int index=(pos.getX()&31)|((pos.getZ()&31)<<5);
        long key=pos.toLong();
        if (biome!=am$biomes[index] || key!=am$columns[index]) {
            am$rain[index]=biome.getTemperature(pos);
            am$columns[index]=key;
            am$biomes[index]=biome;
        }
        return am$rain[index];
    }
}
