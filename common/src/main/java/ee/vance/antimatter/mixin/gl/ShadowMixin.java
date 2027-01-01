package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.gl.GL;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shadows lie on solid ground, so all of them fit into one draw after the entities. */
@Mixin(Render.class)
abstract class ShadowMixin {
    @Inject(method = "renderShadow", at = @At("HEAD")) private void am$begin(Entity e, double x, double y, double z, float alpha, float partial, CallbackInfo ci) { GL.decal(1); }
    @Inject(method = "renderShadow", at = @At("RETURN")) private void am$end(Entity e, double x, double y, double z, float alpha, float partial, CallbackInfo ci) { GL.decal(-1); }
}
