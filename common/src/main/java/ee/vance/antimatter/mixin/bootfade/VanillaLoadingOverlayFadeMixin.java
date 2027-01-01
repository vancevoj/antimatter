package ee.vance.antimatter.mixin.bootfade;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.gui.screens.LoadingOverlay;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Same as the NeoForge overlay: the 1 s hold and 1 s fade after loading become 0.25 s each (input is blocked meanwhile). */
@Mixin(LoadingOverlay.class)
public abstract class VanillaLoadingOverlayFadeMixin {
    @Shadow
    @Final
    private boolean fadeIn;

    @ModifyVariable(method = "render", at = @At(value = "STORE", ordinal = 0), ordinal = 1, require = 0)
    private float antimatter$faster(float fadeOut) {
        if (fadeOut < 0 || fadeIn && Feature.LOADING_FADE.on()) {   // one in the game, not that of the start
            return fadeOut;
        }
        // Snappy UI: close the moment loading is done (2.0 = hold and fade both over). Else 4x faster.
        return Feature.UI_SNAPPY.on() ? 2.0f : Feature.BOOT_FADE.on() ? fadeOut * 4f : fadeOut;
    }
}
