package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.block.BlockDynamicLiquid;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.World;
import net.minecraft.util.math.BlockPos;
import net.minecraft.block.state.IBlockState;

@Mixin(BlockDynamicLiquid.class)
abstract class LiquidFlow {
    @Shadow private boolean isBlocked(World world,BlockPos pos,IBlockState state){ throw new AssertionError(); }

    @Redirect(method={"getPossibleFlowDirections","canFlowInto"},at=@At(value="INVOKE",
            target="Lnet/minecraft/block/BlockDynamicLiquid;isBlocked(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/state/IBlockState;)Z"),require=0)
    private boolean am$open(BlockDynamicLiquid owner,World world,BlockPos pos,IBlockState state) {
        if (Feature.SIM_FLUID_SPREAD.on() && state.getBlock()==net.minecraft.init.Blocks.AIR) return false;
        return isBlocked(world,pos,state);
    }
}
