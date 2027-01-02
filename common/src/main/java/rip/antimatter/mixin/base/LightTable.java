package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.EnumSkyBlock;
import rip.antimatter.sim.Lighting;

@Mixin(World.class)
abstract class LightTable {
    @Inject(method="updateLightByType",at=@At("HEAD"))
    private void am$begin(EnumSkyBlock kind,int x,int y,int z,CallbackInfoReturnable<Boolean> ci) {
        Lighting.begin((World)(Object)this,kind);
    }
    @Inject(method="updateLightByType",at=@At("RETURN"))
    private void am$end(CallbackInfoReturnable<Boolean> ci) { Lighting.end(); }

    @Redirect(method={"updateLightByType","computeLightValue"},at=@At(value="INVOKE",
            target="Lnet/minecraft/world/World;getSavedLightValue(Lnet/minecraft/world/EnumSkyBlock;III)I"),require=0)
    private int am$get(World world,EnumSkyBlock kind,int x,int y,int z) { return Lighting.get(world,kind,x,y,z); }

    @Redirect(method="updateLightByType",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/World;setLightValue(Lnet/minecraft/world/EnumSkyBlock;IIII)V"),require=0)
    private void am$set(World world,EnumSkyBlock kind,int x,int y,int z,int value) { Lighting.set(world,kind,x,y,z,value); }
}
