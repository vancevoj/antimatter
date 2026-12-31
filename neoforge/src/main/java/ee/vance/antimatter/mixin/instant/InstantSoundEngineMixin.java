package ee.vance.antimatter.mixin.instant;

import ee.vance.antimatter.boot.InstantHome;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The early click's audio closes before the game opens its own; from then on the game plays the clicks. */
@Mixin(SoundEngine.class)
public abstract class InstantSoundEngineMixin {
    @Inject(method = "loadLibrary", at = @At("HEAD"), require = 0)
    private void antimatter$earlyClickStops(CallbackInfo ci) {
        InstantHome.realSoundStarting();
    }

    @Inject(method = "loadLibrary", at = @At("RETURN"), require = 0)
    private void antimatter$gameClicks(CallbackInfo ci) {
        InstantHome.realSoundStarted();
    }
}
