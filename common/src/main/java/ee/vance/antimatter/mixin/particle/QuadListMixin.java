package ee.vance.antimatter.mixin.particle;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.modern.ParticleSheet;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticleGroupRenderState;
import org.spongepowered.asm.mixin.Mixin;

/** render.particleFast: a frame reads the particles from the list made after the last tick (see {@link ParticleSheet}). */
@Mixin(QuadParticleGroup.class)
abstract class QuadListMixin {
    @WrapMethod(method = "extractRenderState")
    private ParticleGroupRenderState antimatter$list(Frustum view, Camera camera, float partial, Operation<ParticleGroupRenderState> game) {
        if (!ParticleSheet.on()) return game.call(view, camera, partial);
        QuadParticleGroup self = (QuadParticleGroup) (Object) this;
        if (self.antimatter$sheet == null) self.antimatter$sheet = new ParticleSheet();
        try {
            self.antimatter$sheet.read(self.particles, ee.vance.antimatter.lane.Lane.particles(self), view, camera, partial);
            return ee.vance.antimatter.lane.Lane.particles(self);
        } catch (Throwable t) { // the game says which particle it was
            ee.vance.antimatter.lane.Lane.particles(self).clear();
            Guard.fail(Feature.PARTICLE_FAST, t);
            return game.call(view, camera, partial);
        }
    }
}
