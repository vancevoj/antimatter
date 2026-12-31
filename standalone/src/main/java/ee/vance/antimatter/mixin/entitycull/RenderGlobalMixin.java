package ee.vance.antimatter.mixin.entitycull;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.culling.*;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(RenderGlobal.class)
abstract class RenderGlobalMixin {
    /**
     * The game draws every chest, sign and banner of a section as soon as the section can be seen. One block of room on every side holds open
     * lids and moving pistons; what reaches further (beacons) is in another list and always drawn.
     */
    @Redirect(method = "renderEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/tileentity/TileEntityRendererDispatcher;renderTileEntity(Lnet/minecraft/tileentity/TileEntity;FI)V", ordinal = 0))
    private void am$inView(TileEntityRendererDispatcher d, TileEntity t, float partial, int stage, Entity view, ICamera camera, float p) {
        BlockPos b = t.getPos();
        if (camera instanceof Frustum && Feature.ENTITY_CULL.on() && !((Frustum) camera).isBoxInFrustum(b.getX() - 1, b.getY() - 1, b.getZ() - 1, b.getX() + 2, b.getY() + 2, b.getZ() + 2)) return;
        d.renderTileEntity(t, partial, stage);
    }
}
