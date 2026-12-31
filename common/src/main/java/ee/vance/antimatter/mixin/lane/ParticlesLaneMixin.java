package ee.vance.antimatter.mixin.lane;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.lane.Lane;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Particles are read into arrays the picture before still draws from: two sets of them, in turn. */
@Mixin(QuadParticleGroup.class)
public abstract class ParticlesLaneMixin {
    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, target = "Lnet/minecraft/client/particle/QuadParticleGroup;particleTypeRenderState:Lnet/minecraft/client/renderer/state/level/QuadParticleRenderState;"))
    private QuadParticleRenderState antimatter$turn(QuadParticleRenderState own) {
        return Lane.particles((QuadParticleGroup) (Object) this);
    }
}
