package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.probe.Timeline;
import net.minecraft.world.EnumSkyBlock;

@Mixin(World.class)
abstract class LightTime {
    @Unique private long am$start;
    @Inject(method="updateLightByType",at=@At("HEAD"))
    private void am$start(EnumSkyBlock kind,int x,int y,int z,CallbackInfoReturnable<Boolean> ci) {
        if (Feature.LIGHT_PROBE.on()) am$start = System.nanoTime();
    }
    @Inject(method="updateLightByType",at=@At("RETURN"))
    private void am$stop(EnumSkyBlock kind,int x,int y,int z,CallbackInfoReturnable<Boolean> ci) {
        if (Feature.LIGHT_PROBE.on()) Timeline.light((((World)(Object)this).isRemote?2:0)+(kind==EnumSkyBlock.Sky?1:0),am$start);
    }
}
