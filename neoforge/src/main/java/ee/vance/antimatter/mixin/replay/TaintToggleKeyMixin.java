package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.client.ToggleKeyMapping;

/** Sentinel: sneak and sprint keys are toggle mappings that override isDown (found by the replay self-test). */
@Mixin(ToggleKeyMapping.class)
public abstract class TaintToggleKeyMixin {
    @ModifyReturnValue(require = 0, method = "isDown", at = @At("RETURN"))
    private boolean antimatter$toggledown(boolean v) {
        if (Taint.on) {
            Taint.read(Site.KEY_DOWN, (Object) this, null, v);
        }
        return v;
    }
}
