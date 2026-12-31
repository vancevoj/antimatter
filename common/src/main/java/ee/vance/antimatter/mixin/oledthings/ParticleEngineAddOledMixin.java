package ee.vance.antimatter.mixin.oledthings;

import ee.vance.antimatter.oled.OledEntities;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A particle added while an entity renderer runs marks that renderer as one that must keep running. */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineAddOledMixin {

    @Inject(method = "add", at = @At("HEAD"))
    private void antimatter$oledParticleAdded(Particle particle, CallbackInfo ci) {
        OledEntities.sideEffect("particles");
    }
}
