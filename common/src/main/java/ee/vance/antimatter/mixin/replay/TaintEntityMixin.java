package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Sentinel: entity position, look, distance and pose; keyed on the value read (phase 3). */
@Mixin(Entity.class)
public abstract class TaintEntityMixin {
    @ModifyReturnValue(require = 0, method = "getX()D", at = @At("RETURN"))
    private double antimatter$entityx(double v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_X, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getY()D", at = @At("RETURN"))
    private double antimatter$entityy(double v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_Y, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getZ()D", at = @At("RETURN"))
    private double antimatter$entityz(double v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_Z, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "position", at = @At("RETURN"))
    private Vec3 antimatter$entityposition(Vec3 v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_POSITION, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "blockPosition", at = @At("RETURN"))
    private BlockPos antimatter$entityblockposition(BlockPos v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_BLOCK_POSITION, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"))
    private Vec3 antimatter$entityeye(Vec3 v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_EYE, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"))
    private Vec3 antimatter$entityeyept(Vec3 v, @Local(argsOnly = true) float arg) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_EYE_PT, (Object) this, arg, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D", at = @At("RETURN"))
    private double antimatter$entitydistvec(double v, @Local(argsOnly = true) Vec3 arg) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_DIST_VEC, (Object) this, arg, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "distanceToSqr(Lnet/minecraft/world/entity/Entity;)D", at = @At("RETURN"))
    private double antimatter$entitydistentity(double v, @Local(argsOnly = true) Entity arg) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_DIST_ENTITY, (Object) this, arg, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "distanceTo", at = @At("RETURN"))
    private float antimatter$entitydistanceto(float v, @Local(argsOnly = true) Entity arg) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_DISTANCE_TO, (Object) this, arg, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getXRot()F", at = @At("RETURN"))
    private float antimatter$entityxrot(float v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_X_ROT, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getYRot()F", at = @At("RETURN"))
    private float antimatter$entityyrot(float v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_Y_ROT, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getViewVector", at = @At("RETURN"))
    private Vec3 antimatter$entityview(Vec3 v, @Local(argsOnly = true) float arg) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_VIEW, (Object) this, arg, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getLookAngle", at = @At("RETURN"))
    private Vec3 antimatter$entitylook(Vec3 v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_LOOK, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "isShiftKeyDown", at = @At("RETURN"))
    private boolean antimatter$entityshift(boolean v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_SHIFT, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "isCrouching", at = @At("RETURN"))
    private boolean antimatter$entitycrouch(boolean v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_CROUCH, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "distanceToSqr(DDD)D", at = @At("RETURN"))
    private double antimatter$distxyz(double v, @Local(argsOnly = true, ordinal = 0) double x, @Local(argsOnly = true, ordinal = 1) double y,
                                      @Local(argsOnly = true, ordinal = 2) double z) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_DIST_XYZ, (Object) this, new double[]{x, y, z}, v);
        }
        return v;
    }
}
