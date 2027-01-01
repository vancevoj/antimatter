package ee.vance.antimatter.mixin.snappy;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.gui.screens.LoadingOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Resource reloads in game (resource packs, F3+T) fade the loading screen in over 0.5 s, and vanilla will not close it
 * before that fade has run for a full second, even when loading is already done. Snap the fade-in to complete.
 */
@Mixin(LoadingOverlay.class)
public abstract class LoadingOverlayFadeInMixin {
    @ModifyVariable(method = "render", at = @At(value = "STORE", ordinal = 0), ordinal = 2, require = 0)
    private float antimatter$instantFadeIn(float fadeIn) {
        return fadeIn < 0 || !Feature.UI_SNAPPY.on() || Feature.LOADING_FADE.on() ? fadeIn : 2.0f;
    }
}
