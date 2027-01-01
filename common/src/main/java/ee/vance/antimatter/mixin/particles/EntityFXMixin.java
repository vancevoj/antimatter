package ee.vance.antimatter.mixin.particles;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.fx.Particles;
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
    @Shadow protected float particleScale;
    @Shadow public static double interpPosX, interpPosY, interpPosZ;

    /** Use the same height as Entity in this version. Dedicated brightness overrides still win. */
    @Override public int getBrightnessForRender(float partial) {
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
        if (!Particles.seen(x, y, z, Math.abs(particleScale) * .15F + .01F)) ci.cancel();
    }
}
