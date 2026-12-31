package ee.vance.antimatter.mixin.particle;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.modern.ParticleSheet;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Queue;

/** Particles moved, came or went: the list for the frames is out of date. */
@Mixin(ParticleGroup.class)
abstract class GroupChangeMixin<P extends Particle> {
    @Shadow @Final protected ParticleEngine engine;
    @Shadow @Final protected Queue<P> particles;

    @Shadow
    private void tickParticle(Particle particle) {
        throw new AssertionError();
    }

    /** The game takes a dead particle out of the middle of its queue, which moves up to half of the others by one place each time. Here every particle leaves in front and the living ones go to the back: the same order. */
    @WrapMethod(method = "tickParticles")
    private void antimatter$round(Operation<Void> game) {
        ParticleSheet.changed();
        if (!ParticleSheet.on()) {
            game.call();
            return;
        }
        for (int n = particles.size(); n > 0; n--) {
            P p = particles.poll();
            tickParticle(p);
            if (p.isAlive()) particles.add(p);
            else p.getParticleLimit().ifPresent(limit -> engine.updateCount(limit, -1));
        }
    }

    @Inject(method = "add", at = @At("HEAD"))
    private void antimatter$more(CallbackInfoReturnable<Boolean> cir) {
        ParticleSheet.changed();
    }
}
