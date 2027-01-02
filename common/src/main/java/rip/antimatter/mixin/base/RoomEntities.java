package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.entity.RenderManager;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.visual.Room;
import net.minecraft.entity.*;
import net.minecraft.client.renderer.culling.ICamera;

@Mixin(RenderManager.class)
abstract class RoomEntities {
    @Inject(method = "shouldRender", at = @At("RETURN"), cancellable = true)
    private void am$behindWall(Entity entity, ICamera camera, double x, double y, double z, CallbackInfoReturnable<Boolean> ci) {
        if (ci.getReturnValueZ() && Feature.ENTITY_CULL.on()
                && rip.antimatter.cull.EntityCull.mob((RenderManager)(Object)this, entity)) ci.setReturnValue(false);
    }

    @Inject(method="shouldRender",at=@At("HEAD"),cancellable=true)
    private void am$room(Entity entity,ICamera camera,double x,double y,double z,CallbackInfoReturnable<Boolean> ci) {
        if (!Feature.OLED_ENTITIES.on() || !Room.hidden() || entity.isGlowing() || entity.hasCustomName()
                || entity.getAlwaysRenderNameTag() || entity.ignoreFrustumCheck || entity.isBeingRidden()) return;
        if (entity instanceof EntityLiving) {
            if (((EntityLiving)entity).getLeashed() || entity.width>3 || entity.height>4) return;
        } else if (!(entity instanceof net.minecraft.entity.item.EntityItem)) return;
        double reach=3+Math.max(entity.width,entity.height)+Math.abs(entity.posX-entity.lastTickPosX)
                +Math.abs(entity.posY-entity.lastTickPosY)+Math.abs(entity.posZ-entity.lastTickPosZ);
        if (Room.outside(entity.posX,entity.posY,entity.posZ,reach)) ci.setReturnValue(false);
    }
}
