package rip.antimatter.mixin.zoom;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rip.antimatter.client.Zoom;

/** The zoom hears about its key here. */
@Mixin(KeyMapping.class)
abstract class KeyMappingZoomMixin {
    @Inject(method = "set", at = @At("HEAD"))
    private static void antimatter$zoomKey(InputConstants.Key key, boolean held, CallbackInfo ci) {
        Zoom.key(key, held);
    }

    @Inject(method = "releaseAll", at = @At("HEAD"))
    private static void antimatter$zoomEnds(CallbackInfo ci) {
        Zoom.released();
    }
}
