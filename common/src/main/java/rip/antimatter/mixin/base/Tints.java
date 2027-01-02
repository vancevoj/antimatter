package rip.antimatter.mixin.base;

import rip.antimatter.visual.BiomeBlend;
import rip.antimatter.visual.Effects;
import net.minecraft.block.*;
import net.minecraft.world.IBlockAccess;
import net.minecraft.block.material.Material;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({BlockGrass.class, BlockLeaves.class, BlockLiquid.class})
abstract class Tints {
    @Inject(method = "colorMultiplier", at = @At("HEAD"), cancellable = true)
    private void am$color(IBlockAccess world, int x, int y, int z, CallbackInfoReturnable<Integer> ci) {
        int radius = Effects.radius();
        if (radius == 1) return;
        Block block = (Block)(Object)this;
        if (block instanceof BlockLiquid && block.getMaterial() != Material.water) return;
        // Old leaves select their constant pine and birch colors before calling this base method.
        int layer = block instanceof BlockGrass ? 0 : block instanceof BlockLeaves ? 1 : 2;
        ci.setReturnValue(BiomeBlend.color(world, x, y, z, layer, radius));
    }
}
