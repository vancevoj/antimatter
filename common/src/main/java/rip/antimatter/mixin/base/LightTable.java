package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import rip.antimatter.sim.Lighting;

@Mixin(World.class)
abstract class LightTable {
    @Inject(method="checkLightFor",at=@At("HEAD"))
    private void am$begin(EnumSkyBlock kind,BlockPos pos,CallbackInfoReturnable<Boolean> ci) {
        Lighting.begin((World)(Object)this,kind);
    }
    @Inject(method="checkLightFor",at=@At("RETURN"))
    private void am$end(CallbackInfoReturnable<Boolean> ci) { Lighting.end(); }

    @Redirect(method={"checkLightFor","getRawLight"},at=@At(value="INVOKE",
            target="Lnet/minecraft/world/World;getLightFor(Lnet/minecraft/world/EnumSkyBlock;Lnet/minecraft/util/math/BlockPos;)I"),require=0)
    private int am$get(World world,EnumSkyBlock kind,BlockPos pos) { return Lighting.get(world,kind,pos); }

    @Redirect(method="checkLightFor",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/World;setLightFor(Lnet/minecraft/world/EnumSkyBlock;Lnet/minecraft/util/math/BlockPos;I)V"),require=0)
    private void am$set(World world,EnumSkyBlock kind,BlockPos pos,int value) { Lighting.set(world,kind,pos,value); }
}
