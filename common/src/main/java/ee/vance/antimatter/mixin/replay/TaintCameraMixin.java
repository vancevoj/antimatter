package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Sentinel: the camera, keyed on the value read (phase 3). */
@Mixin(Camera.class)
public abstract class TaintCameraMixin {
    @ModifyReturnValue(require = 0, method = "getPosition", at = @At("RETURN"))
    private Vec3 antimatter$cameraposition(Vec3 v) {
        if (Taint.on) {
            Taint.read(Site.CAMERA_POSITION, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getBlockPosition", at = @At("RETURN"))
    private BlockPos antimatter$camerablockposition(BlockPos v) {
        if (Taint.on) {
            Taint.read(Site.CAMERA_BLOCK_POSITION, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "rotation", at = @At("RETURN"))
    private Quaternionf antimatter$camerarotation(Quaternionf v) {
        if (Taint.on) {
            Taint.read(Site.CAMERA_ROTATION, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getLookVector", at = @At("RETURN"))
    private Vector3f antimatter$cameralook(Vector3f v) {
        if (Taint.on) {
            Taint.read(Site.CAMERA_LOOK, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getUpVector", at = @At("RETURN"))
    private Vector3f antimatter$cameraup(Vector3f v) {
        if (Taint.on) {
            Taint.read(Site.CAMERA_UP, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getLeftVector", at = @At("RETURN"))
    private Vector3f antimatter$cameraleft(Vector3f v) {
        if (Taint.on) {
            Taint.read(Site.CAMERA_LEFT, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getEntity", at = @At("RETURN"))
    private Entity antimatter$cameraentity(Entity v) {
        if (Taint.on) {
            Taint.read(Site.CAMERA_ENTITY, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getFluidInCamera", at = @At("RETURN"))
    private FogType antimatter$camerafluid(FogType v) {
        if (Taint.on) {
            Taint.read(Site.CAMERA_FLUID, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getXRot", at = @At("RETURN"))
    private float antimatter$cameraxrot(float v) {
        if (Taint.on) {
            Taint.read(Site.CAMERA_X_ROT, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getYRot", at = @At("RETURN"))
    private float antimatter$camerayrot(float v) {
        if (Taint.on) {
            Taint.read(Site.CAMERA_Y_ROT, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "isDetached", at = @At("RETURN"))
    private boolean antimatter$cameradetached(boolean v) {
        if (Taint.on) {
            Taint.read(Site.CAMERA_DETACHED, (Object) this, null, v);
        }
        return v;
    }
}
