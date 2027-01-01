package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.early.InstantWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;

@Mixin(MouseHandler.class)
abstract class MouseStart {
    @Inject(method = "onPress", at = @At("HEAD"), cancellable = true)
    private void antimatter$press(long window, int button, int action, int mods, CallbackInfo ci) {
        if (!InstantWindow.showing()) return;
        var m = Minecraft.getInstance();
        if (m.getOverlay() != null && InstantWindow.press(m.mouseHandler.xpos(), m.mouseHandler.ypos(), button, action)) ci.cancel();
    }
}
