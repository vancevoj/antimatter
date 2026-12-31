package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.client.CameraType;
import net.minecraft.client.Options;

/** Sentinel: first or third person. */
@Mixin(Options.class)
public abstract class TaintOptionsMixin {
    @ModifyReturnValue(require = 0, method = "getCameraType", at = @At("RETURN"))
    private CameraType antimatter$optionscameratype(CameraType v) {
        if (Taint.on) {
            Taint.read(Site.OPTIONS_CAMERA_TYPE, (Object) this, null, v);
        }
        return v;
    }
}
