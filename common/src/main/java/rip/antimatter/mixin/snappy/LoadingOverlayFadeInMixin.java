package rip.antimatter.mixin.snappy;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import rip.antimatter.core.Feature;
import net.minecraft.client.gui.screens.LoadingOverlay;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.At;

/** The loading screen goes the moment loading is done: the game holds it for a second, then fades it for another, and in game first fades it in. */
@Mixin(LoadingOverlay.class)
abstract class LoadingOverlayFadeInMixin {
    @Shadow @Final private boolean fadeIn;

    @Unique
    private boolean antimatter$snaps() {
        return Feature.UI_SNAPPY.on() && !(fadeIn && Feature.LOADING_FADE.on());
    }

    @ModifyConstant(method = "extractRenderState",
        constant = {@Constant(floatValue = 500f),
                    @Constant(floatValue = 1000f)})
    private float antimatter$fadeMillis(float millis) {
        return antimatter$snaps() ? 1f : millis;
    }

    @ModifyReturnValue(method = "isReadyToFadeOut", at = @At("RETURN"))
    private boolean antimatter$ready(boolean ready) {
        return ready || antimatter$snaps();
    }
}
