package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.gl.GL;
import net.minecraft.client.renderer.tileentity.TileEntitySignRenderer;
import net.minecraft.tileentity.TileEntitySign;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The writing lies on the board: the writing of all signs fits into one draw. */
@Mixin(TileEntitySignRenderer.class)
abstract class SignMixin {
    @Unique private static final String am$decalIn = "render(Lnet/minecraft/tileentity/TileEntitySign;DDDFIF)V", am$mask = "Lnet/minecraft/client/renderer/GlStateManager;depthMask(Z)V";

    @Inject(method = am$decalIn, at = @At(value = "INVOKE", target = am$mask, ordinal = 0)) private void am$begin(TileEntitySign t, double x, double y, double z, float partial, int stage, float alpha, CallbackInfo ci) { GL.decal(1); }
    @Inject(method = am$decalIn, at = @At(value = "INVOKE", target = am$mask, ordinal = 1)) private void am$end(TileEntitySign t, double x, double y, double z, float partial, int stage, float alpha, CallbackInfo ci) { GL.decal(-1); }
}
