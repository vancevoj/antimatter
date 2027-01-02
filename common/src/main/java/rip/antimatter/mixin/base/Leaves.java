package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.block.BlockLeaves;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(net.minecraft.block.BlockLeavesBase.class)
abstract class Leaves {
    @Inject(method = "shouldSideBeRendered", at = @At("HEAD"), cancellable = true)
    private void am$outer(IBlockAccess view, int x,int y,int z, int face, CallbackInfoReturnable<Boolean> ci) {
        if (Feature.LEAF_CULL.on() && view.getBlock(x,y,z) instanceof BlockLeaves)
            ci.setReturnValue(false);
    }
}
