package ee.vance.antimatter.mixin.oledthings;

import ee.vance.antimatter.oled.OledEntities;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A sound started while an entity renderer runs marks that renderer as one that must keep running. */
@Mixin(SoundManager.class)
public abstract class SoundManagerOledMixin {
    @Inject(method = "play", at = @At("HEAD"))
    private void antimatter$oledSound(SoundInstance sound, CallbackInfo ci) {
        OledEntities.sideEffect("sounds");
    }

    @Inject(method = "playDelayed", at = @At("HEAD"))
    private void antimatter$oledSoundLater(SoundInstance sound, int delay, CallbackInfo ci) {
        OledEntities.sideEffect("sounds");
    }
}
