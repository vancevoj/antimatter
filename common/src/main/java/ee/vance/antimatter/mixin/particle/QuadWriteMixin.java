package ee.vance.antimatter.mixin.particle;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.modern.ParticleQuads;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.spongepowered.asm.mixin.Mixin;

/** render.particleFast: a layer of particles written in one go (see {@link ParticleQuads}). */
@Mixin(QuadParticleRenderState.class)
abstract class QuadWriteMixin {
    @WrapMethod(method = "buildLayer")
    private void antimatter$layer(SingleQuadParticle.Layer layer, VertexConsumer to, Operation<Void> game) {
        if (ParticleQuads.on() && to.getClass() == BufferBuilder.class) {
            QuadParticleRenderState.Storage s = ((QuadParticleRenderState) (Object) this).particles.get(layer);
            if (s != null && ParticleQuads.layer(s, (BufferBuilder) to, x -> game.call(layer, x))) return;
        }
        game.call(layer, to);
    }
}
