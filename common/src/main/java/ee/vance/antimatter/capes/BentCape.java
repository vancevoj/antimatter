package ee.vance.antimatter.capes;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerCapeModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Pose;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

/**
 * The bent cape as a model like any other, so that everything that draws models (the game, the crowd on several cores,
 * a shader pack's shadow) draws it too. One part that takes the place of the player's back, with one box that writes itself.
 */
public final class BentCape extends Model<AvatarRenderState> {
    /** Poses the back the way the game does. */
    private final PlayerCapeModel game;
    private final Box box;
    private final CapeBody limbs = new CapeBody();

    private BentCape(PlayerCapeModel game, Box box) {
        super(new ModelPart(List.of(box), Map.of()), RenderTypes::entitySolid);
        this.game = game;
        this.box = box;
    }

    /** Null when it cannot be made (another mod's player models): the game's own cape stays then. */
    public static BentCape of(EntityModelSet models) {
        try {
            return new BentCape(new PlayerCapeModel(models.bakeLayer(ModelLayers.PLAYER_CAPE)), new Box());
        } catch (Throwable t) {
            Guard.fail(Feature.CAPE_PHYSICS, t);
            return null;
        }
    }

    @Override
    public void setupAnim(AvatarRenderState state) {
        game.setupAnim(state);
        ModelPart to = root(), back = game.body;
        to.setPos(back.x, back.y, back.z);
        to.setRotation(back.xRot, back.yRot, back.zRot);
        CapeDrawn drawn = (CapeDrawn) state;
        CapeMotion m = drawn.antimatter$cape();
        double away = drawn.antimatter$away();
        if (m == null) return;
        // the limbs as they are drawn in this picture
        boolean close = away < CapeMesh.CLOSE * CapeMesh.CLOSE && state.pose != Pose.SLEEPING;
        if (close) {
            limbs.body(back.y, back.xRot, back.yRot, CapeHooks.wears(state), state.isPassenger, m.pushed);
            limbs.arm(game.rightArm.y, game.rightArm.xRot, game.rightArm.yRot, game.rightArm.zRot);
            limbs.arm(game.leftArm.y, game.leftArm.xRot, game.leftArm.yRot, game.leftArm.zRot);
            limbs.leg(game.rightLeg.y, game.rightLeg.z, game.rightLeg.xRot, game.rightLeg.yRot, game.rightLeg.zRot);
            limbs.leg(game.leftLeg.y, game.leftLeg.z, game.leftLeg.xRot, game.leftLeg.yRot, game.leftLeg.zRot);
            limbs.head(game.head.y, game.head.xRot, game.head.yRot);
        }
        // where the cape is fixed moves with the armour in the pose already (CapeLayer)
        box.writer.mesh.shape(CapeMesh.rows(away), m, close ? limbs : null, back.xRot, 0, 2, CapeMesh.game(away),
                (6 + state.capeLean / 2 + state.capeFlap) * (float) (Math.PI / 180) + back.xRot, state.capeLean2 / 2 * (float) (Math.PI / 180));
    }

    private static final class Box extends ModelPart.Cube {
        final CapeWriter writer = new CapeWriter();

        Box() {
            super(0, 0, -5, 0, 0, 10, 16, 1, 0, 0, 0, false, 64, 32, EnumSet.allOf(Direction.class));
        }

        @Override
        public void compile(PoseStack.Pose pose, VertexConsumer out, int light, int overlay, int color) {
            try {
                writer.write(pose.pose(), pose.normal(), out, light, overlay, color);
            } catch (Throwable e) {
                Guard.fail(Feature.CAPE_PHYSICS, e);
            }
        }
    }
}
