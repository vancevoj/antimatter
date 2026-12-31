package ee.vance.antimatter.capes;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Solo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.ClientAvatarEntity;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.Items;

import java.util.Set;

/**
 * Cape Physics in 26.4.1: while a player is read for a frame, on whichever core does it, the cape moves on and its shape
 * is noted; {@link BentCape} draws it later. Every player is read by one core at a time.
 */
public final class CapeHooks {
    private static volatile boolean looked;

    private CapeHooks() {
    }

    /** After the game has read its own numbers for the cape. */
    public static void read(Avatar avatar, ClientAvatarEntity client, AvatarRenderState state, float partial) {
        if (!Feature.CAPE_PHYSICS.on()) return; // and the cape layer asks too
        try {
            CapeDrawn drawn = (CapeDrawn) state;
            drawn.antimatter$cape(null, 0);
            if (!state.showCape || state.isInvisible || state.isSpectator || state.skin.cape() == null || state.chestEquipment.is(Items.ELYTRA)) return;
            if (!looked && !look()) return;
            Minecraft mc = Minecraft.getInstance();
            boolean picture = partial == 1 && mc.gui.screen() != null; // in a menu always whole ticks
            double away = picture ? 0 : state.distanceToCameraSq;
            if (away >= CapeMesh.END * CapeMesh.END) return;
            CapeWearer wearer = (CapeWearer) client.avatarState();
            CapeMotion motion = wearer.antimatter$cape();
            if (motion == null) wearer.antimatter$cape(motion = new CapeMotion());
            if (picture) partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            if (state.pose == Pose.SLEEPING) {
                motion.flat();
            } else {
                float swim = avatar.getSwimAmount(1), tilt = 0;
                if (state.isFallFlying || state.isAutoSpinAttack) tilt = -90 - avatar.getXRot();
                else if (swim > 0) tilt = swim * (state.isInWater ? -90 - avatar.getXRot() : -90);
                var walk = avatar.walkAnimation;
                motion.tick(avatar.tickCount, (float) (avatar.getX() - avatar.xo), (float) (avatar.getY() - avatar.yo), (float) (avatar.getZ() - avatar.zo), avatar.yBodyRotO, avatar.yBodyRot,
                        state.isCrouching ? 0.5F : 0, tilt * Mth.DEG_TO_RAD, wears(state), walk.speed(0), walk.speed(), swim, state.isInWater, state.isPassenger, avatar.isSwinging());
                motion.sample(partial);
            }
            drawn.antimatter$cape(motion, away);
        } catch (Throwable t) {
            Guard.fail(Feature.CAPE_PHYSICS, t);
        }
    }

    /** The armour a cape has to stay clear of. */
    static int wears(AvatarRenderState state) {
        return (state.chestEquipment.isEmpty() ? 0 : CapeBody.CHEST) | (state.legsEquipment.isEmpty() ? 0 : CapeBody.LEGS)
                | (state.feetEquipment.isEmpty() ? 0 : CapeBody.FEET) | (state.headEquipment.isEmpty() ? 0 : CapeBody.HEAD);
    }

    /** Another mod that draws the cape instead of the game keeps it. */
    private static synchronized boolean look() {
        if (!looked && !Solo.alone()) {
            for (String c : new String[]{"net/minecraft/client/renderer/entity/layers/CapeLayer", "net/minecraft/client/model/player/PlayerCapeModel"}) {
                for (var hit : ForeignPatches.hits(c, Set.of("submit", "setupAnim"))) {
                    if (hit.replacesBody()) Guard.disable(Feature.CAPE_PHYSICS, "another mod draws the cape: " + hit.mixin());
                }
            }
        }
        looked = true;
        return Feature.CAPE_PHYSICS.on();
    }
}
