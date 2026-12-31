package ee.vance.antimatter.mixin.instant;

import com.mojang.blaze3d.platform.SDLEventHandler;
import ee.vance.antimatter.start.Start;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While it is put together the game twice throws away what was pressed until then. On the early title somebody may just have pressed F11 or a button: that is heard first. */
@Mixin(SDLEventHandler.class)
abstract class EventsStartMixin {
    @Inject(method = "flushInputEvents", at = @At("HEAD"))
    private void antimatter$first(CallbackInfo ci) {
        if (Start.on()) Start.listen();
    }
}
