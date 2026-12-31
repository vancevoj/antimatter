package ee.vance.antimatter.mixin.clienttick;

import ee.vance.antimatter.modern.ParticleTeam;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleGroup.class)
abstract class ParticleHadMixin {
    @Inject(method = "tickParticle", at = @At("HEAD"), cancellable = true)
    private void antimatter$had(Particle particle, CallbackInfo ci) {
        if (ParticleTeam.had(particle)) ci.cancel();
    }
}
