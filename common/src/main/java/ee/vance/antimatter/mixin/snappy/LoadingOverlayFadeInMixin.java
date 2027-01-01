package ee.vance.antimatter.mixin.snappy;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.gui.screens.LoadingOverlay;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** The loading screen goes the moment loading is done: the game holds it for a second, then fades it for another, and in game first fades it in. */
@Mixin(LoadingOverlay.class)
abstract class LoadingOverlayFadeInMixin {
    @Shadow
    @Final
    private boolean fadeIn;

    /** Not where the player wants the fade: in the game, never at the start. */
    @Unique
    private boolean antimatter$snaps() {
        return Feature.UI_SNAPPY.on() && !(fadeIn && Feature.LOADING_FADE.on());
    }

    @ModifyReturnValue(method = "fadeInAnim", at = @At("RETURN"))
    private float antimatter$in(float t) {
        return t < 0 || !antimatter$snaps() ? t : 2;
    }

    @ModifyReturnValue(method = "fadeOutAnim", at = @At("RETURN"))
    private float antimatter$out(float t) {
        return t < 0 || !antimatter$snaps() ? t : 2;
    }

    @ModifyReturnValue(method = "isReadyToFadeOut", at = @At("RETURN"))
    private boolean antimatter$ready(boolean ready) {
        return ready || antimatter$snaps();
    }
}
