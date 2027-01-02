package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.util.*;
import net.minecraft.entity.Entity;
import net.minecraft.world.WorldProviderSurface;

@Mixin(World.class)
abstract class SkyColor {
    @Unique private Vec3 am$color;
    @Unique private long am$time,am$day,am$position;
    @Unique private float am$partial,am$rain,am$thunder;
    @Unique private int am$lightning;
    @Unique private BiomeGenBase am$biome;
    @Unique private boolean am$reading;
    @Inject(method="getSkyColor",at=@At("HEAD"),cancellable=true)
    private void am$sky(Entity camera,float partial,CallbackInfoReturnable<Vec3> ci) {
        am$reading=false;
        if (!Feature.SKY_COLOR.on()) return;
        World w=(World)(Object)this;
        if (!w.isRemote || w.provider.getClass()!=WorldProviderSurface.class || !rip.antimatter.bench.Edition.standard()) return;
        BlockPos cell=new BlockPos(camera);
        BiomeGenBase biome=w.getBiomeGenForCoords(cell);
        if (am$color!=null && w.getTotalWorldTime()==am$time && w.getWorldTime()==am$day && am$partial==partial
                && am$lightning==w.getLastLightningBolt() && am$position==cell.toLong() && biome==am$biome
                && am$rain==w.getRainStrength(partial) && am$thunder==w.getThunderStrength(partial)) {
            ci.setReturnValue(am$color);
            return;
        }
        am$time=w.getTotalWorldTime(); am$day=w.getWorldTime(); am$partial=partial;
        am$position=cell.toLong(); am$biome=biome; am$lightning=w.getLastLightningBolt();
        am$rain=w.getRainStrength(partial); am$thunder=w.getThunderStrength(partial);
        am$color=null;
        am$reading=true;
    }
    @Inject(method="getSkyColor",at=@At("RETURN"))
    private void am$store(CallbackInfoReturnable<Vec3> ci) {
        if (am$reading) am$color=ci.getReturnValue();
        am$reading=false;
    }
}
