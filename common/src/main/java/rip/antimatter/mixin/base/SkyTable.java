package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.biome.BiomeGenBase;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(BiomeGenBase.class)
abstract class SkyTable {
    @Unique private final int[] am$colors=new int[16];
    @Unique private final int[] am$temperatures=new int[16];
    @Unique private int am$known;

    @Inject(method="getSkyColorByTemp",at=@At("HEAD"),cancellable=true)
    private void am$lookup(float temperature,CallbackInfoReturnable<Integer> ci) {
        if (!Feature.SKY_TABLE.on()) return;
        int key=Float.floatToRawIntBits(temperature);
        int index=(key*0x9e3779b9)>>>28;
        if ((am$known & 1<<index)!=0 && key==am$temperatures[index]) ci.setReturnValue(am$colors[index]);
    }
    @Inject(method="getSkyColorByTemp",at=@At("RETURN"))
    private void am$save(float temperature,CallbackInfoReturnable<Integer> ci) {
        if (!Feature.SKY_TABLE.on()) return;
        int key=Float.floatToRawIntBits(temperature);
        int index=(key*0x9e3779b9)>>>28;
        am$temperatures[index]=key;
        am$colors[index]=ci.getReturnValue();
        am$known|=1<<index;
    }
}
