package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.client.gui.screens.Screen;

/** Sentinel: modifier keys read through Screen helpers. */
@Mixin(Screen.class)
public abstract class TaintScreenMixin {
    @ModifyReturnValue(require = 0, method = "hasShiftDown", at = @At("RETURN"))
    private static boolean antimatter$screenshift(boolean v) {
        if (Taint.on) {
            Taint.read(Site.SCREEN_SHIFT, null, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "hasControlDown", at = @At("RETURN"))
    private static boolean antimatter$screencontrol(boolean v) {
        if (Taint.on) {
            Taint.read(Site.SCREEN_CONTROL, null, null, v);
        }
        return v;
    }

    @ModifyReturnValue(require = 0, method = "hasAltDown", at = @At("RETURN"))
    private static boolean antimatter$screenalt(boolean v) {
        if (Taint.on) {
            Taint.read(Site.SCREEN_ALT, null, null, v);
        }
        return v;
    }
}
