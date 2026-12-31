package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.gl.GL;
import net.minecraft.client.renderer.entity.layers.LayerEnderDragonEyes;
import net.minecraft.entity.boss.EntityDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The glow has exactly the shape of the body below it. */
@Mixin(LayerEnderDragonEyes.class)
abstract class EnderDragonEyesMixin {
    @Inject(method = "doRenderLayer(Lnet/minecraft/entity/boss/EntityDragon;FFFFFFF)V", at = @At("HEAD")) private void am$begin(EntityDragon e, float a, float b, float c, float d, float f, float g, float h, CallbackInfo ci) { GL.decal(2); }
    @Inject(method = "doRenderLayer(Lnet/minecraft/entity/boss/EntityDragon;FFFFFFF)V", at = @At("RETURN")) private void am$end(EntityDragon e, float a, float b, float c, float d, float f, float g, float h, CallbackInfo ci) { GL.decal(-2); }
}
