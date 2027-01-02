package rip.antimatter.mixin.base;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import rip.antimatter.core.Feature;
import net.minecraft.block.BlockDynamicLiquid;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.World;

@Mixin(BlockDynamicLiquid.class)
abstract class LiquidFlow {
    @Inject(method="func_149809_q",at=@At("HEAD"),cancellable=true)
    private void am$open(World world, int x, int y, int z, CallbackInfoReturnable<Boolean> ci) {
        if (!Feature.SIM_FLUID_SPREAD.on()) return;
        // Resolve common terrain in one lookup. Leave special blocks and modded materials to the game.
        Block target = world.getBlock(x, y, z);
        if (target == Blocks.air) ci.setReturnValue(true);
        else if (target == Blocks.stone || target == Blocks.dirt || target == Blocks.grass
                || target == Blocks.netherrack || target == Blocks.bedrock) ci.setReturnValue(false);
    }
}
