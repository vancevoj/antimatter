package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.client.player.LocalPlayer;

/** Sentinel: the local player overrides sneak, crouch, item use and view angles (found by the replay self-test). */
@Mixin(LocalPlayer.class)
public abstract class TaintLocalPlayerMixin {
    @ModifyReturnValue(require = 0, method = "isShiftKeyDown", at = @At("RETURN"))
    private boolean antimatter$localshift(boolean v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_SHIFT, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "isCrouching", at = @At("RETURN"))
    private boolean antimatter$localcrouch(boolean v) {
        if (Taint.on) {
            Taint.read(Site.ENTITY_CROUCH, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "isUsingItem", at = @At("RETURN"))
    private boolean antimatter$localusing(boolean v) {
        if (Taint.on) {
            Taint.read(Site.LIVING_USING, (Object) this, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getViewXRot", at = @At("RETURN"))
    private float antimatter$localviewx(float v, @Local(argsOnly = true) float arg) {
        if (Taint.on) {
            Taint.read(Site.LOCAL_VIEW_X, (Object) this, arg, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "getViewYRot", at = @At("RETURN"))
    private float antimatter$localviewy(float v, @Local(argsOnly = true) float arg) {
        if (Taint.on) {
            Taint.read(Site.LOCAL_VIEW_Y, (Object) this, arg, v);
        }
        return v;
    }
}
