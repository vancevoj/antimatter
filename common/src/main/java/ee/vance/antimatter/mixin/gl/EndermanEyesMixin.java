package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.gl.GL;
import net.minecraft.client.renderer.entity.layers.LayerEndermanEyes;
import net.minecraft.entity.monster.EntityEnderman;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The glow has exactly the shape of the body below it. */
@Mixin(LayerEndermanEyes.class)
abstract class EndermanEyesMixin {
    @Inject(method = "doRenderLayer(Lnet/minecraft/entity/monster/EntityEnderman;FFFFFFF)V", at = @At("HEAD")) private void am$begin(EntityEnderman e, float a, float b, float c, float d, float f, float g, float h, CallbackInfo ci) { GL.decal(2); }
    @Inject(method = "doRenderLayer(Lnet/minecraft/entity/monster/EntityEnderman;FFFFFFF)V", at = @At("RETURN")) private void am$end(EntityEnderman e, float a, float b, float c, float d, float f, float g, float h, CallbackInfo ci) { GL.decal(-2); }
}
