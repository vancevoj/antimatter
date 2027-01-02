package rip.antimatter.mixin.entitycull;

import rip.antimatter.cull.EntityCull;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
abstract class RenderGlobalMixin {
    @Inject(method = "renderEntities", at = @At("HEAD"))
    private void am$begin(EntityLivingBase view, ICamera camera, float partial, CallbackInfo ci) {
        EntityCull.begin(view, camera, partial);
    }

    @Inject(method = "renderEntities", at = @At("RETURN"))
    private void am$end(CallbackInfo ci) {
        EntityCull.end();
    }

    // Limit the test to regular block entities. Global renderers and block breaking keep their own passes.
    @Redirect(method = "renderEntities", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/renderer/tileentity/TileEntityRendererDispatcher;renderTileEntity(Lnet/minecraft/tileentity/TileEntity;F)V"))
    private void am$inView(TileEntityRendererDispatcher dispatcher, TileEntity tile, float partial) {
        if (!EntityCull.tile(dispatcher, tile)) dispatcher.renderTileEntity(tile, partial);
    }
}
