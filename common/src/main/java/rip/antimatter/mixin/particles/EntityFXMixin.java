package rip.antimatter.mixin.particles;

import rip.antimatter.core.Feature;
import rip.antimatter.fx.Particles;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(EntityFX.class)
abstract class EntityFXMixin extends Entity {
    private EntityFXMixin(World world) { super(world); }
    @Shadow protected int particleTextureIndexX, particleTextureIndexY;
    @Shadow protected float particleScale, particleRed, particleGreen, particleBlue, particleAlpha;
    @Shadow protected TextureAtlasSprite particleIcon;
    @Shadow public static double interpPosX, interpPosY, interpPosZ;

    /** Keep this on the client particle class. Specialized particles still override it. */
    @Override public int getBrightnessForRender(float partial) {
        if (!Feature.PARTICLE_LIGHT.on()) return super.getBrightnessForRender(partial);
        int cached = Particles.light(worldObj, posX, posY + getEyeHeight(), posZ);
        return cached < 0 ? super.getBrightnessForRender(partial) : cached;
    }

    @Inject(method = "renderParticle", at = @At("HEAD"), cancellable = true)
    private void am$draw(WorldRenderer b, Entity e, float partial, float rx, float rz, float ryz, float rxy, float rxz, CallbackInfo ci) {
        if (Feature.OLED_PARTICLES.on() && rip.antimatter.visual.Room.hidden()) {
            double reach = 1 + Math.abs(particleScale) * .25 + Math.abs(posX - prevPosX) + Math.abs(posY - prevPosY) + Math.abs(posZ - prevPosZ);
            if (rip.antimatter.visual.Room.outside(posX, posY, posZ, reach)) { ci.cancel(); return; }
        }
        if (!Feature.PARTICLE_FAST.on() || !Feature.PARTICLES.on() || b.getVertexFormat() != DefaultVertexFormats.PARTICLE_POSITION_TEX_COLOR_LMAP) return;
        ci.cancel();
        float s = 0.1F * particleScale;
        float x = (float) (prevPosX + (posX - prevPosX) * partial - interpPosX), y = (float) (prevPosY + (posY - prevPosY) * partial - interpPosY), z = (float) (prevPosZ + (posZ - prevPosZ) * partial - interpPosZ);
        if (!Particles.seen(x, y, z, Math.abs(s) * 1.5F + .01F)) return;
        float u0 = particleTextureIndexX / 16.0F, u1 = u0 + 0.0624375F, v0 = particleTextureIndexY / 16.0F, v1 = v0 + 0.0624375F;
        TextureAtlasSprite t = particleIcon;
        if (t != null) {
            u0 = t.getMinU();
            u1 = t.getMaxU();
            v0 = t.getMinV();
            v1 = t.getMaxV();
        }
        Particles.square(b, x, y, z, s, rx, rz, ryz, rxy, rxz, u0, u1, v0, v1, particleRed, particleGreen, particleBlue, particleAlpha, getBrightnessForRender(partial));
    }
}
