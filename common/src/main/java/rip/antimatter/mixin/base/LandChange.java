package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import rip.antimatter.land.Land;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class LandChange {
    @Inject(method = "markBlockForUpdate", at = @At("HEAD"))
    private void am$changed(BlockPos pos, CallbackInfo ci) {
        if (!Feature.DISTANT_LAND.on()) return;
        World world = net.minecraft.client.Minecraft.getMinecraft().theWorld;
        if (world instanceof WorldClient)
            Land.touched((WorldClient) world, pos.getX() >> 4, pos.getZ() >> 4);
    }
}
