package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.early.InstantWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.mojang.blaze3d.platform.Window;
import ee.vance.antimatter.boot.InstantDisplay;

@Mixin(Window.class)
abstract class WindowStart {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$picture(CallbackInfo ci) {
        InstantDisplay.window((Window)(Object)this);
    }
}
