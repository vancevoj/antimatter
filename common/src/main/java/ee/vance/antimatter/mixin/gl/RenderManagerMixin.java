package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.gl.GL;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Every entity is one thing: solid parts of different entities may be drawn in any order. */
@Mixin(RenderManager.class)
abstract class RenderManagerMixin {
    @Inject(method = "doRenderEntity", at = @At("HEAD")) private void am$begin(Entity e, double x, double y, double z, float yaw, float partial, boolean box, CallbackInfoReturnable<Boolean> ci) { GL.object(true); }
    @Inject(method = "doRenderEntity", at = @At("RETURN")) private void am$end(Entity e, double x, double y, double z, float yaw, float partial, boolean box, CallbackInfoReturnable<Boolean> ci) { GL.object(false); }
}
