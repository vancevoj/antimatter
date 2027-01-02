package rip.antimatter.mixin.base;

import rip.antimatter.scale.FrameGen;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderManager.class)
abstract class MovingEntities {
    @Inject(method = "doRenderEntity", at = @At("HEAD")) private void am$begin(Entity e, double x, double y, double z, float yaw, float partial, boolean box, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> ci) { FrameGen.entity(e, x, y, z); }
}
