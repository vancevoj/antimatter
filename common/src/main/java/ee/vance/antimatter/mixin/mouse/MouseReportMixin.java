package ee.vance.antimatter.mixin.mouse;

import com.mojang.blaze3d.platform.SDLEventHandler;
import ee.vance.antimatter.frame.MouseHooks;
import org.lwjgl.sdl.SDL_Event;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The time a mouse report was made. */
@Mixin(SDLEventHandler.class)
abstract class MouseReportMixin {
    @Inject(method = "handleMouseMotionEvent", at = @At("HEAD"))
    private void antimatter$stamp(SDL_Event event, CallbackInfo ci) {
        var m = event.motion();
        MouseHooks.arrived(m.timestamp(), m.x(), m.y());
    }
}
