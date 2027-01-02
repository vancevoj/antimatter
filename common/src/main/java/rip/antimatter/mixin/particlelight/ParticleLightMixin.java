package rip.antimatter.mixin.particlelight;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import rip.antimatter.fx.ParticleLight;

/** Particle light read once per block and frame (see {@link ParticleLight}): particles crowd into the same blocks. */
@Mixin(Particle.class)
abstract class ParticleLightMixin {
    @Shadow @Final protected ClientLevel level;
    @Shadow protected double x, y, z;

    @WrapMethod(method = "getLightColor")
    private int antimatter$shared(float partial, Operation<Integer> game) {
        return ParticleLight.active(level) ? ParticleLight.light(x, y, z) : game.call(partial);
    }
}
