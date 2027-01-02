package rip.antimatter.capes;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.gl.GL;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.util.ResourceLocation;

/** One cloth per wearer, one scratch mesh on the render thread. */
public final class CapeHooks {
    private static final CapeWriter WRITER = new CapeWriter();
    private static final CapeBody LIMBS = new CapeBody();
    private static final float RAD = (float) (Math.PI / 180);

    private CapeHooks() {}

    private static boolean wearing(AbstractClientPlayer player, EntityEquipmentSlot slot) {
        return !player.getItemStackFromSlot(slot).isEmpty();
    }

    public static boolean draw(AbstractClientPlayer player, ModelPlayer model, float partial, ResourceLocation cape) {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            boolean picture = partial == 1 && mc.currentScreen != null;
            double away = picture ? 0 : mc.getRenderManager().getDistanceToCamera(player.posX, player.posY, player.posZ);
            if (away >= CapeMesh.END * CapeMesh.END) return false;
            CapeWearer wearer = (CapeWearer) player;
            CapeMotion motion = wearer.antimatter$cape();
            if (motion == null) wearer.antimatter$cape(motion = new CapeMotion());
            if (picture) partial = mc.getRenderPartialTicks();
            ModelRenderer body = model.bipedBody;
            int wears = (wearing(player, EntityEquipmentSlot.CHEST) ? CapeBody.CHEST : 0)
                    | (wearing(player, EntityEquipmentSlot.LEGS) ? CapeBody.LEGS : 0)
                    | (wearing(player, EntityEquipmentSlot.FEET) ? CapeBody.FEET : 0)
                    | (wearing(player, EntityEquipmentSlot.HEAD) ? CapeBody.HEAD : 0);
            boolean lies = player.isPlayerSleeping(), armoured = (wears & CapeBody.CHEST) != 0;
            if (lies) {
                motion.flat();
            } else {
                float tilt = player.isElytraFlying() ? (-90 - player.rotationPitch) * RAD : 0;
                motion.tick(player.ticksExisted, (float) (player.posX - player.prevPosX), (float) (player.posY - player.prevPosY),
                        (float) (player.posZ - player.prevPosZ), player.prevRenderYawOffset,
                        picture ? player.prevRenderYawOffset : player.renderYawOffset, body.rotateAngleX, tilt, wears,
                        player.prevLimbSwingAmount, player.limbSwingAmount, 0, player.isInWater(), model.isRiding, player.isSwingInProgress);
                motion.sample(partial);
            }
            float game = CapeMesh.game(away), lift = 0, sway = 0;
            if (game > 0) {
                // Blend into the normal rigid cloak at the last few blocks of cloth simulation.
                float yaw = RAD * mix(player.prevRenderYawOffset, player.renderYawOffset, partial);
                double sn = Math.sin(yaw), cs = Math.cos(yaw);
                double dx = offset(player.prevChasingPosX - player.prevPosX, player.chasingPosX - player.posX, partial);
                double dy = offset(player.prevChasingPosY - player.prevPosY, player.chasingPosY - player.posY, partial);
                double dz = offset(player.prevChasingPosZ - player.prevPosZ, player.chasingPosZ - player.posZ, partial);
                double bob = 32 * mix(player.prevCameraYaw, player.cameraYaw, partial)
                        * Math.sin(6 * mix(player.prevDistanceWalkedModified, player.distanceWalkedModified, partial));
                lift = (float) (6 + Math.max(-6, Math.min(32, dy * 10)) + Math.max(0, 50 * (dx * sn - dz * cs))
                        + bob + (player.isSneaking() ? 25 : 0)) * RAD;
                sway = (float) (-50 * (dx * cs + dz * sn)) * RAD;
            }
            // the limbs as they are drawn in this picture
            ModelRenderer right = model.bipedRightArm, left = model.bipedLeftArm, legR = model.bipedRightLeg, legL = model.bipedLeftLeg;
            boolean close = away < CapeMesh.CLOSE * CapeMesh.CLOSE && !lies;
            if (close) {
                LIMBS.body(body.rotationPointY, body.rotateAngleX, body.rotateAngleY, wears, model.isRiding, motion.pushed);
                LIMBS.arm(right.rotationPointY, right.rotateAngleX, right.rotateAngleY, right.rotateAngleZ);
                LIMBS.arm(left.rotationPointY, left.rotateAngleX, left.rotateAngleY, left.rotateAngleZ);
                LIMBS.leg(legR.rotationPointY, legR.rotationPointZ, legR.rotateAngleX, legR.rotateAngleY, legR.rotateAngleZ);
                LIMBS.leg(legL.rotationPointY, legL.rotationPointZ, legL.rotateAngleX, legL.rotateAngleY, legL.rotateAngleZ);
                LIMBS.head(model.bipedHead.rotationPointY, model.bipedHead.rotateAngleX, model.bipedHead.rotateAngleY);
            }
            WRITER.mesh.shape(CapeMesh.rows(away), motion, close ? LIMBS : null, body.rotateAngleX, armoured ? -0.85F : 0, armoured ? 3.1F : 2, game, lift, sway);
            GlStateManager.color(1, 1, 1, 1);
            mc.getTextureManager().bindTexture(cape);
            GlStateManager.pushMatrix();
            try {
                GlStateManager.translate(body.rotationPointX / 16, body.rotationPointY / 16, body.rotationPointZ / 16);
                GlStateManager.rotate(body.rotateAngleZ / RAD, 0, 0, 1);
                GlStateManager.rotate(body.rotateAngleY / RAD, 0, 1, 0);
                GlStateManager.rotate(body.rotateAngleX / RAD, 1, 0, 0);
                if (Feature.GL.on()) GL.sync();
                WRITER.write();
            } finally { GlStateManager.popMatrix(); }
            return true;
        } catch (Throwable error) {
            Guard.fail(Feature.CAPE_PHYSICS, "draw cape", error);
            return false;
        }
    }

    private static float mix(float a, float b, float t) { return a + (b - a) * t; }
    private static double offset(double a, double b, float t) { return a + (b - a) * t; }
}
