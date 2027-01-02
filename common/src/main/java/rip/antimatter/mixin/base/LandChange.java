package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import rip.antimatter.land.Land;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class LandChange {
    @Inject(method = "notifyBlockUpdate", at = @At("HEAD"))
    private void am$changed(World world, BlockPos pos, IBlockState old, IBlockState next, int flags, CallbackInfo ci) {
        if (Feature.DISTANT_LAND.on() && world instanceof WorldClient)
            Land.touched((WorldClient) world, pos.getX() >> 4, pos.getZ() >> 4);
    }
}
