package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.gl.GL;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every block entity is one thing, like {@link RenderManagerMixin}. */
@Mixin(TileEntityRendererDispatcher.class)
abstract class BlockEntityMixin {
    @Inject(method = "render(Lnet/minecraft/tileentity/TileEntity;DDDFIF)V", at = @At("HEAD")) private void am$begin(TileEntity t, double x, double y, double z, float partial, int stage, float alpha, CallbackInfo ci) { GL.object(true); }
    @Inject(method = "render(Lnet/minecraft/tileentity/TileEntity;DDDFIF)V", at = @At("RETURN")) private void am$end(TileEntity t, double x, double y, double z, float partial, int stage, float alpha, CallbackInfo ci) { GL.object(false); }
}
