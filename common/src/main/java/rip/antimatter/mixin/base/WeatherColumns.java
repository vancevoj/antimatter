package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.biome.BiomeGenBase;

@Mixin(EntityRenderer.class)
abstract class WeatherColumns {
    @Unique private final BiomeGenBase[] am$biomes=new BiomeGenBase[1024];
    @Unique private final long[] am$columns=new long[1024];
    @Unique private final float[] am$rain=new float[1024];

    @Redirect(method={"renderRainSnow","addRainParticles"},at=@At(value="INVOKE",
            target="Lnet/minecraft/world/biome/BiomeGenBase;getFloatTemperature(III)F"),require=0)
    private float am$temperature(BiomeGenBase biome,int x,int y,int z) {
        if (!Feature.WEATHER_CACHE.on()) return biome.getFloatTemperature(x,y,z);
        int index=(x&31)|((z&31)<<5);
        long key=((long)x<<38) | ((z&0x3ffffffL)<<12) | (y&4095);
        if (biome!=am$biomes[index] || key!=am$columns[index]) {
            am$rain[index]=biome.getFloatTemperature(x,y,z);
            am$columns[index]=key;
            am$biomes[index]=biome;
        }
        return am$rain[index];
    }
}
