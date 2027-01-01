package ee.vance.antimatter.mixin.entitycull;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(RenderGlobal.class)
abstract class RenderGlobalMixin {
    /** Only skip built-in renderers of known size. Beams and third-party models can reach much farther. */
    @Redirect(method = "renderEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/tileentity/TileEntityRendererDispatcher;renderTileEntity(Lnet/minecraft/tileentity/TileEntity;F)V"))
    private void am$inView(TileEntityRendererDispatcher dispatcher, TileEntity tile, float partial,
                           EntityLivingBase view, ICamera camera, float time) {
        if (Feature.ENTITY_CULL.on() && camera instanceof Frustrum && tile != null) {
            Class<?> type = tile.getClass();
            if (type == TileEntityChest.class || type == TileEntityEnderChest.class || type == TileEntityPiston.class
                    || type == TileEntitySign.class || type == TileEntitySkull.class) {
                int x = tile.xCoord, y = tile.yCoord, z = tile.zCoord;
                if (!((Frustrum)camera).isBoxInFrustum(x - 1, y - 1, z - 1, x + 2, y + 2, z + 2)) return;
            }
        }
        dispatcher.renderTileEntity(tile, partial);
    }
}
