package ee.vance.antimatter.mixin.bootfade;

import ee.vance.antimatter.core.Feature;
import net.neoforged.neoforge.client.loading.NeoForgeLoadingOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * NeoForge's loading screen holds for 1 s after loading is done, then fades for 1 s, and blocks input for both.
 * Runs that clock 4x faster: 0.25 s hold, 0.25 s fade.
 */
@Mixin(NeoForgeLoadingOverlay.class)
public abstract class LoadingOverlayFadeMixin {
    @ModifyVariable(method = "render", at = @At(value = "STORE", ordinal = 0), ordinal = 1, require = 0)
    private float antimatter$faster(float fadeTimer) {
        if (fadeTimer < 0) {
            return fadeTimer;
        }
        // Snappy UI: close the moment loading is done (2.0 = hold and fade both over). Else 4x faster.
        return Feature.UI_SNAPPY.on() ? 2.0f : Feature.BOOT_FADE.on() ? fadeTimer * 4f : fadeTimer;
    }
}
