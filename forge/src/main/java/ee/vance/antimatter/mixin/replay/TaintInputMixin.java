package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.client.KeyMapping;

/** Sentinel: key state, keyed on the value read. */
@Mixin({KeyMapping.class, net.minecraft.client.ToggleKeyMapping.class})
public abstract class TaintInputMixin {
    @ModifyReturnValue(require = 0, method = "isDown", at = @At("RETURN"))
    private boolean antimatter$keydown(boolean v) {
        if (Taint.on) {
            Taint.read(Site.KEY_DOWN, (Object) this, null, v);
        }
        return v;
    }
}
