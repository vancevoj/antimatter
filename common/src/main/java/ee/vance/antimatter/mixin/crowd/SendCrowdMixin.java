package ee.vance.antimatter.mixin.crowd;

import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import ee.vance.antimatter.modern.Crowd;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The other cores have to be done with the vertices before the graphics card gets to see them. */
@Mixin(FrontendCommandEncoder.class)
abstract class SendCrowdMixin {
    @Inject(method = "submit", at = @At("HEAD"))
    private void antimatter$copied(CallbackInfo ci) {
        Crowd.copied();
    }
}
