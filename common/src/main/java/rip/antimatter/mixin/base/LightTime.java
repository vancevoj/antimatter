package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.probe.Timeline;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.util.math.BlockPos;

@Mixin(World.class)
abstract class LightTime {
    @Unique private long am$start;
    @Inject(method="checkLightFor",at=@At("HEAD"))
    private void am$start(EnumSkyBlock kind,BlockPos pos,CallbackInfoReturnable<Boolean> ci) {
        if (Feature.LIGHT_PROBE.on()) am$start = System.nanoTime();
    }
    @Inject(method="checkLightFor",at=@At("RETURN"))
    private void am$stop(EnumSkyBlock kind,BlockPos pos,CallbackInfoReturnable<Boolean> ci) {
        if (Feature.LIGHT_PROBE.on()) Timeline.light((((World)(Object)this).isRemote?2:0)+(kind==EnumSkyBlock.SKY?1:0),am$start);
    }
}
