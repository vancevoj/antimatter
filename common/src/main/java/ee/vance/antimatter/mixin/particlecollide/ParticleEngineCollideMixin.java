package ee.vance.antimatter.mixin.particlecollide;

import ee.vance.antimatter.fx.ParticleCollide;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The particle tick is the window in which section palettes are read once (no block changes while particles tick). */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineCollideMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void antimatter$collideTick(CallbackInfo ci) {
        ParticleCollide.tickBegin();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void antimatter$collideTickEnd(CallbackInfo ci) {
        ParticleCollide.tickEnd();
    }
}
