package rip.antimatter.mixin.particles;

import rip.antimatter.core.Feature;
import rip.antimatter.fx.Particles;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityFX.class)
abstract class EntityFXMixin extends Entity {
    private EntityFXMixin(World world) { super(world); }
    @Shadow protected float particleScale, particleRed, particleGreen, particleBlue, particleAlpha;
    @Shadow protected int particleTextureIndexX, particleTextureIndexY;
    @Shadow protected net.minecraft.util.IIcon particleIcon;
    @Shadow public static double interpPosX, interpPosY, interpPosZ;

    /** Use the same height as Entity in this version. Dedicated brightness overrides still win. */
    @Override public int getBrightnessForRender(float partial) {
        if (!Feature.PARTICLE_LIGHT.on()) return super.getBrightnessForRender(partial);
        int light = Particles.light(worldObj, posX,
                posY - yOffset + (boundingBox.maxY - boundingBox.minY) * .66, posZ);
        return light < 0 ? super.getBrightnessForRender(partial) : light;
    }

    @Inject(method = "renderParticle", at = @At("HEAD"), cancellable = true)
    private void am$visible(Tessellator target, float partial, float a, float b, float c, float d, float e, CallbackInfo ci) {
        if (!Feature.PARTICLES.on()) return;
        float x = (float)(prevPosX + (posX - prevPosX) * partial - interpPosX);
        float y = (float)(prevPosY + (posY - prevPosY) * partial - interpPosY);
        float z = (float)(prevPosZ + (posZ - prevPosZ) * partial - interpPosZ);
        float range = Math.abs(particleScale) * .15F + .01F;
        if (!Particles.seen(x, y, z, range) || (Feature.OLED_PARTICLES.on()
                && rip.antimatter.visual.Room.outside(x + interpPosX, y + interpPosY, z + interpPosZ, range))) {
            ci.cancel();
            return;
        }
        if (!Feature.PARTICLE_FAST.on() || !(target instanceof Particles.Sink)) return;
        float u = particleTextureIndexX / 16f, v = particleTextureIndexY / 16f;
        float right = u + .0624375f, bottom = v + .0624375f;
        if (particleIcon != null) {
            u = particleIcon.getMinU();
            v = particleIcon.getMinV();
            right = particleIcon.getMaxU();
            bottom = particleIcon.getMaxV();
        }
        target.setColorRGBA_F(particleRed, particleGreen, particleBlue, particleAlpha);
        float size = particleScale * .1f;
        if (((Particles.Sink)target).am$particle(x, y, z, a * size, b * size, c * size, d * size, e * size,
                u, v, right, bottom)) ci.cancel();
    }
}
