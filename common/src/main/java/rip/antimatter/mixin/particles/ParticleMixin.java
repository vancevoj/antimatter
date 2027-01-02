package rip.antimatter.mixin.particles;

import rip.antimatter.core.Feature;
import rip.antimatter.fx.Particles;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(Particle.class)
abstract class ParticleMixin {
    @Shadow protected World world;
    @Shadow protected double prevPosX, prevPosY, prevPosZ, posX, posY, posZ;
    @Shadow protected int particleTextureIndexX, particleTextureIndexY;
    @Shadow protected float particleScale, particleRed, particleGreen, particleBlue, particleAlpha, particleAngle;
    @Shadow protected TextureAtlasSprite particleTexture;
    @Shadow public static double interpPosX, interpPosY, interpPosZ;

    @Shadow public abstract int getBrightnessForRender(float partial);

    @Inject(method = "getBrightnessForRender", at = @At("HEAD"), cancellable = true)
    private void am$light(float partial, CallbackInfoReturnable<Integer> ci) {
        if (!Feature.PARTICLE_LIGHT.on()) return;
        int l = Particles.light(world, posX, posY, posZ);
        if (l >= 0) ci.setReturnValue(l);
    }

    @Inject(method = "renderParticle", at = @At("HEAD"), cancellable = true)
    private void am$draw(BufferBuilder b, Entity e, float partial, float rx, float rz, float ryz, float rxy, float rxz, CallbackInfo ci) {
        if (Feature.OLED_PARTICLES.on() && rip.antimatter.visual.Room.hidden()) {
            double reach=1+Math.abs(particleScale)*.25+Math.abs(posX-prevPosX)+Math.abs(posY-prevPosY)+Math.abs(posZ-prevPosZ);
            if (rip.antimatter.visual.Room.outside(posX,posY,posZ,reach)) { ci.cancel(); return; }
        }
        if (particleAngle != 0 || !Feature.PARTICLE_FAST.on() || !Feature.PARTICLES.on() || b.getVertexFormat() != DefaultVertexFormats.PARTICLE_POSITION_TEX_COLOR_LMAP) return;
        ci.cancel();
        float s = 0.1F * particleScale;
        float x = (float) (prevPosX + (posX - prevPosX) * partial - interpPosX), y = (float) (prevPosY + (posY - prevPosY) * partial - interpPosY), z = (float) (prevPosZ + (posZ - prevPosZ) * partial - interpPosZ);
        if (!Particles.seen(x, y, z, Math.abs(s) * 1.5F + .01F)) return;
        float u0 = particleTextureIndexX / 16.0F, u1 = u0 + 0.0624375F, v0 = particleTextureIndexY / 16.0F, v1 = v0 + 0.0624375F;
        TextureAtlasSprite t = particleTexture;
        if (t != null) {
            u0 = t.getMinU();
            u1 = t.getMaxU();
            v0 = t.getMinV();
            v1 = t.getMaxV();
        }
        Particles.square(b, x, y, z, s, rx, rz, ryz, rxy, rxz, u0, u1, v0, v1, particleRed, particleGreen, particleBlue, particleAlpha, getBrightnessForRender(partial));
    }
}
