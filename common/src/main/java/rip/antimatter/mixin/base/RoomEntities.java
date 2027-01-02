package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.entity.RenderManager;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.visual.Room;
import net.minecraft.entity.*;

@Mixin(RenderManager.class)
abstract class RoomEntities {
    @Inject(method = "renderEntitySimple", at = @At("HEAD"), cancellable = true)
    private void am$behindWall(Entity entity, float partial, CallbackInfoReturnable<Boolean> ci) {
        if (Feature.ENTITY_CULL.on()
                && rip.antimatter.cull.EntityCull.mob((RenderManager)(Object)this, entity)) ci.setReturnValue(false);
    }

    @Inject(method="renderEntitySimple",at=@At("HEAD"),cancellable=true)
    private void am$room(Entity entity,float partial,CallbackInfoReturnable<Boolean> ci) {
        if (!Feature.OLED_ENTITIES.on() || !Room.hidden() || entity.ignoreFrustumCheck || entity.riddenByEntity != null) return;
        if (entity instanceof EntityLiving) {
            EntityLiving living=(EntityLiving)entity;
            if (living.hasCustomNameTag() || living.getAlwaysRenderNameTag() || living.getLeashed() || entity.width>3 || entity.height>4) return;
        } else if (!(entity instanceof net.minecraft.entity.item.EntityItem)) return;
        double reach=3+Math.max(entity.width,entity.height)+Math.abs(entity.posX-entity.lastTickPosX)
                +Math.abs(entity.posY-entity.lastTickPosY)+Math.abs(entity.posZ-entity.lastTickPosZ);
        if (Room.outside(entity.posX,entity.posY,entity.posZ,reach)) ci.setReturnValue(false);
    }
}
