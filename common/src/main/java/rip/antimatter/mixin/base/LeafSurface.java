package rip.antimatter.mixin.base;

import rip.antimatter.terrain.LeafTextures;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLeaves;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(RenderBlocks.class)
abstract class LeafSurface {
    @Shadow public IBlockAccess blockAccess;
    @Shadow private IIcon overrideBlockTexture;
    @Unique private int am$joins;
    @Unique private int am$x, am$y, am$z;

    @Inject(method = "renderStandardBlock", at = @At("HEAD"))
    private void am$shape(Block block, int x, int y, int z, CallbackInfoReturnable<Boolean> ci) {
        am$joins = 0;
        if (!(block instanceof BlockLeaves) || overrideBlockTexture != null) return;
        am$x = x;
        am$y = y;
        am$z = z;
        am$joins = LeafTextures.mask(blockAccess, x, y, z);
    }

    @Inject(method = "getBlockIcon(Lnet/minecraft/block/Block;Lnet/minecraft/world/IBlockAccess;IIII)Lnet/minecraft/util/IIcon;",
            at = @At("RETURN"), cancellable = true)
    private void am$surface(Block block, IBlockAccess view, int x, int y, int z, int side, CallbackInfoReturnable<IIcon> ci) {
        if (am$joins != 0 && x == am$x && y == am$y && z == am$z && block instanceof BlockLeaves)
            ci.setReturnValue(LeafTextures.select(ci.getReturnValue(), am$joins, side, x, y, z));
    }
}
