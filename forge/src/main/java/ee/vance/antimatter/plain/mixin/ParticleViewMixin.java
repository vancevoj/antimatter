package ee.vance.antimatter.plain.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.oled.OledParticles;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.SingleQuadParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Plain Minecraft draws every particle, also behind the camera. NeoForge tests each one's box, a block larger on every side. */
@Mixin(ParticleEngine.class)
abstract class ParticleViewMixin {
    @WrapWithCondition(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/Particle;render(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/client/Camera;F)V"))
    private boolean antimatter$inView(Particle p, VertexConsumer out, Camera camera, float partial) {
        // Other kinds (a picked up item, the elder guardian in your face) may draw anywhere.
        if (!Feature.OLED_PARTICLES.on() || !(p instanceof SingleQuadParticle q)) return true;
        var view = ((FrustumAccess) Minecraft.getInstance().levelRenderer).antimatter$view();
        if (view == null) return true;
        var box = p.getBoundingBox().inflate(Math.max(1.0, q.getQuadSize(partial) * 1.5));
        return view.isVisible(box) && !OledParticles.hidden(p, box);
    }
}
