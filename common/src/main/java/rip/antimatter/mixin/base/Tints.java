package rip.antimatter.mixin.base;

import rip.antimatter.visual.BiomeBlend;
import rip.antimatter.visual.Effects;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeColorHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BiomeColorHelper.class)
abstract class Tints {
    @Inject(method = "getGrassColorAtPos", at = @At("HEAD"), cancellable = true)
    private static void am$grass(IBlockAccess world, BlockPos pos, CallbackInfoReturnable<Integer> ci) {
        int radius = Effects.radius();
        if (radius != 1) ci.setReturnValue(BiomeBlend.color(world, pos, 0, radius));
    }

    @Inject(method = "getFoliageColorAtPos", at = @At("HEAD"), cancellable = true)
    private static void am$foliage(IBlockAccess world, BlockPos pos, CallbackInfoReturnable<Integer> ci) {
        int radius = Effects.radius();
        if (radius != 1) ci.setReturnValue(BiomeBlend.color(world, pos, 1, radius));
    }

    @Inject(method = "getWaterColorAtPos", at = @At("HEAD"), cancellable = true)
    private static void am$water(IBlockAccess world, BlockPos pos, CallbackInfoReturnable<Integer> ci) {
        int radius = Effects.radius();
        if (radius != 1) ci.setReturnValue(BiomeBlend.color(world, pos, 2, radius));
    }
}
