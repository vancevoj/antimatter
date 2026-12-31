package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.boot.GameClick;
import ee.vance.antimatter.early.Instant;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The sound device of the early menus closes before the game opens its own; from then on the game plays the clicks. */
@Mixin(SoundEngine.class)
abstract class SoundEngineStartMixin {
    @Inject(method = "loadLibrary", at = @At("HEAD"), require = 0)
    private void antimatter$earlyClickStops(CallbackInfo ci) {
        Instant.realSoundStarting();
    }

    @Inject(method = "loadLibrary", at = @At("RETURN"), require = 0)
    private void antimatter$gameClicks(CallbackInfo ci) {
        Instant.gameClick = () -> GameClick.play();
    }
}
