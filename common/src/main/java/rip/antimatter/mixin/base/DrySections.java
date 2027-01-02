package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.block.material.Material;
import rip.antimatter.mesher.Snapshots;

@Mixin(World.class)
abstract class DrySections {
    @Inject(method="isMaterialInBB",at=@At("HEAD"),cancellable=true)
    private void am$dry(AxisAlignedBB box,Material liquid,CallbackInfoReturnable<Boolean> ci) {
        if (Snapshots.dry((World)(Object)this,box,liquid)) ci.setReturnValue(false);
    }
    @Inject(method="handleMaterialAcceleration",at=@At("HEAD"),cancellable=true)
    private void am$flow(AxisAlignedBB box,Material liquid,net.minecraft.entity.Entity actor,CallbackInfoReturnable<Boolean> ci) {
        if (Snapshots.dry((World)(Object)this,box,liquid)) ci.setReturnValue(false);
    }
}
