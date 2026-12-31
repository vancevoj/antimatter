package ee.vance.antimatter.capes;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Solo;
import ee.vance.antimatter.mixin.capemotion.CloakAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.Set;

/** Cape Physics in 1.21.1: the game's cape layer asks here before it draws its stiff box. Game thread only. */
public final class CapeHooks {
    private static final CapeWriter WRITER = new CapeWriter();
    private static final CapeBody LIMBS = new CapeBody();
    /** The player's pose before the game turns it for the cape. */
    private static final Matrix4f POSE = new Matrix4f();
    private static final Matrix3f NORMAL = new Matrix3f(), BACK = new Matrix3f();
    private static final Quaternionf TURN = new Quaternionf();
    private static boolean looked;

    private CapeHooks() {
    }

    public static void before(PoseStack poses) {
        POSE.set(poses.last().pose());
        NORMAL.set(poses.last().normal());
    }

    /** True: the bent cape was written. Else the game's own is drawn. */
    public static boolean draw(AbstractClientPlayer player, PlayerModel<?> model, PoseStack poses, VertexConsumer out, int light, int overlay, float partial) {
        try {
            if (!looked && !look() || !((CloakAccess) model).antimatter$cloak().visible) return false;
            Minecraft mc = Minecraft.getInstance();
            // in a menu: always whole ticks, and the game turns the body for the picture
            boolean picture = partial == 1 && mc.screen != null;
            double away = picture ? 0 : mc.getEntityRenderDispatcher().distanceToSqr(player);
            if (away >= CapeMesh.END * CapeMesh.END) return false;
            CapeWearer wearer = (CapeWearer) player;
            CapeMotion motion = wearer.antimatter$cape();
            if (motion == null) wearer.antimatter$cape(motion = new CapeMotion());
            if (picture) partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
            ModelPart body = model.body;
            int wears = (player.getItemBySlot(EquipmentSlot.CHEST).isEmpty() ? 0 : CapeBody.CHEST) | (player.getItemBySlot(EquipmentSlot.LEGS).isEmpty() ? 0 : CapeBody.LEGS)
                    | (player.getItemBySlot(EquipmentSlot.FEET).isEmpty() ? 0 : CapeBody.FEET) | (player.getItemBySlot(EquipmentSlot.HEAD).isEmpty() ? 0 : CapeBody.HEAD);
            boolean lies = player.hasPose(Pose.SLEEPING), armoured = (wears & CapeBody.CHEST) != 0;
            if (lies) {
                motion.flat();
            } else {
                float swim = player.getSwimAmount(1), tilt = 0;
                if (player.isFallFlying() || player.isAutoSpinAttack()) tilt = -90 - player.getXRot();
                else if (swim > 0) tilt = swim * (player.isInWater() ? -90 - player.getXRot() : -90);
                var walk = player.walkAnimation;
                motion.tick(player.tickCount, (float) (player.getX() - player.xo), (float) (player.getY() - player.yo), (float) (player.getZ() - player.zo), player.yBodyRotO,
                        picture ? player.yBodyRotO : player.yBodyRot, body.xRot, tilt * Mth.DEG_TO_RAD, wears, walk.speed(0), walk.speed(), swim, player.isInWater(), model.riding, player.swinging);
                motion.sample(partial);
            }
            float game = CapeMesh.game(away), lift = 0, sway = 0;
            if (game > 0) {
                // how the game has turned its own: read off the pose, so what other mods do to it counts too
                BACK.set(NORMAL).transpose().mul(poses.last().normal());
                sway = (float) Math.asin(Math.clamp(-BACK.m10(), -1, 1));
                lift = (float) Math.atan2(BACK.m12(), BACK.m11());
            }
            // the limbs as they are drawn in this picture
            ModelPart right = model.rightArm, left = model.leftArm, legR = model.rightLeg, legL = model.leftLeg;
            boolean close = away < CapeMesh.CLOSE * CapeMesh.CLOSE && !lies;
            if (close) {
                LIMBS.body(body.y, body.xRot, body.yRot, wears, model.riding, motion.pushed);
                LIMBS.arm(right.y, right.xRot, right.yRot, right.zRot);
                LIMBS.arm(left.y, left.xRot, left.yRot, left.zRot);
                LIMBS.leg(legR.y, legR.z, legR.xRot, legR.yRot, legR.zRot);
                LIMBS.leg(legL.y, legL.z, legL.xRot, legL.yRot, legL.zRot);
                LIMBS.head(model.head.y, model.head.xRot, model.head.yRot);
            }
            WRITER.mesh.shape(CapeMesh.rows(away), motion, close ? LIMBS : null, body.xRot, armoured ? -0.85F : 0, armoured ? 3.1F : 2, game, lift, sway);
            TURN.rotationZYX(body.zRot, body.yRot, body.xRot);
            POSE.translate(body.x / 16, body.y / 16, body.z / 16).rotate(TURN);
            NORMAL.rotate(TURN);
            WRITER.write(POSE, NORMAL, out, light, overlay, -1);
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.CAPE_PHYSICS, t);
            return false;
        }
    }

    /** Another mod that draws the cape instead of the game keeps it. */
    private static boolean look() {
        looked = true;
        if (Solo.alone()) return true;
        for (var hit : ForeignPatches.hits("net/minecraft/client/renderer/entity/layers/CapeLayer", Set.of("render"))) {
            if (!hit.replacesBody()) continue;
            Guard.disable(Feature.CAPE_PHYSICS, "another mod draws the cape: " + hit.mixin());
            return false;
        }
        return true;
    }
}
