package ee.vance.antimatter.mixin.drc;

import ee.vance.antimatter.drc.Drc;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Present point between particle ticks. */
@Mixin(ParticleEngine.class)
abstract class PointsParticleDrcMixin {
    @Inject(method = "tickParticle", at = @At("HEAD"))
    private void antimatter$drcPoint(CallbackInfo ci) {
        Drc.point();
    }
}
