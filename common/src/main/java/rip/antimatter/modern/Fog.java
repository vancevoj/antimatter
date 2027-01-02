package rip.antimatter.modern;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.state.CreeperRenderState;
import net.minecraft.client.renderer.entity.state.EndCrystalRenderState;
import net.minecraft.client.renderer.entity.state.EnderDragonRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.GuardianRenderState;
import net.minecraft.client.renderer.entity.state.LightningBoltRenderState;
import net.minecraft.client.renderer.entity.state.WitherRenderState;
import net.minecraft.client.renderer.state.LevelRenderState;
import net.minecraft.world.level.block.entity.BeaconBeamOwner;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BoundingBoxRenderable;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector4f;
import rip.antimatter.api.ShaderBridge;
import rip.antimatter.core.Feature;

/**
 * Where land is lost in fog completely. While the game draws no sky (the Nether, boss fog, lava, powder snow, blindness,
 * darkness) the empty picture is the fog's own colour, and so is every pixel of land beyond the end of the fog: whether
 * that land is drawn cannot be told. Everything behind it is just as deep in the fog. The few things the game draws
 * without the fog of their place (beams, the world border, charged creepers) switch this off while they are there.
 */
public final class Fog {
    private static final float NEVER = Float.POSITIVE_INFINITY;
    /** How far a beam or a glow reaches out of its place at most. */
    private static final double REACH = 48;
    /** The two shapes of the game's fog (fog.glsl), as this frame's fog was sent to the card: distance to the eye; and the larger of the distances sideways and up or down. */
    private static float round = NEVER, wide = NEVER;
    private static boolean full;
    private static double ex, ey, ez;
    private static String why = "not used yet";

    private Fog() {
    }

    /** What the card was told about this frame's fog. */
    public static void told(Vector4f colour, float roundStart, float roundEnd, float wideStart, float wideEnd) {
        round = roundStart < roundEnd && roundEnd >= 0 ? roundEnd : NEVER;
        wide = wideStart < wideEnd && wideEnd >= 0 ? wideEnd : NEVER;
        full = colour.w == 1;
    }

    /** Whether fog hides land in this frame. After everything that is seen was read, before anything is drawn. {@code clear}: the colour the picture will be emptied with. */
    public static boolean take(LevelRenderState level, ClientLevel world, boolean sky, Vector4f clear) {
        if (!Feature.TERRAIN_FOG_CULL.on()) return false;
        Vec3 eye = level.cameraRenderState.pos;
        why = sky ? "the sky is behind it" : !full || round == NEVER && wide == NEVER ? "there is none" : level.worldBorderRenderState.alpha > 0 ? "the world border is near"
                : !level.blockBreakingRenderStates.isEmpty() && Math.min(round, wide) < REACH ? "a block is being broken" : ShaderBridge.packActive() ? "a shader pack draws"
                : shines(level, Math.min(round, wide)) || world == null || beams(world) ? "something shines through it" : null;
        if (why != null) return false;
        why = near(clear.x) || near(clear.y) || near(clear.z) ? "its colour is between two steps" : "hides land";
        if (why.charAt(0) == 'i') return false;
        ex = eye.x;
        ey = eye.y;
        ez = eye.z;
        // The game rounds the colour it empties the picture with down, and the card the colour of land in fog to the nearest step: where land is left out now, the latter is right.
        clear.x = step(clear.x);
        clear.y = step(clear.y);
        clear.z = step(clear.z);
        return true;
    }

    /** Halfway between two steps of the picture's 255 the card may go either way, and then land in fog could not be told from the empty picture by its colour, but by one step. */
    private static boolean near(float c) {
        float s = Math.clamp(c, 0, 1) * 255;
        return Math.abs(s - (float) Math.floor(s) - 0.5F) < 0.11F; // a card may be off by 0.6 steps instead of half a one
    }

    private static float step(float c) {
        return (Math.round(Math.clamp(c, 0, 1) * 255) + 0.25F) / 255;
    }

    /** A glow is added to the picture, fog colour included, and beams know no fog: land has to hide them as always. */
    private static boolean shines(LevelRenderState level, double end) {
        for (EntityRenderState s : level.entityRenderStates) {
            if (!(s instanceof CreeperRenderState c ? c.isPowered : s instanceof WitherRenderState w ? w.isPowered : s instanceof EnderDragonRenderState || s instanceof EndCrystalRenderState || s instanceof GuardianRenderState
                    || s instanceof LightningBoltRenderState)) continue;
            if (Math.sqrt(s.distanceToCameraSq) + REACH > end) return true;
        }
        return false;
    }

    private static boolean beams(ClientLevel world) {
        for (BlockEntity b : world.getGloballyRenderedBlockEntities()) {
            if (b instanceof BeaconBeamOwner o ? !o.getBeamSections().isEmpty() : !(b instanceof BoundingBoxRenderable)) return true;
        }
        return false;
    }

    /** All of the box lies where the fog is at its thickest. */
    static boolean hides(double x0, double y0, double z0, double x1, double y1, double z1) {
        double dx = Math.max(0, Math.max(x0 - ex, ex - x1)), dy = Math.max(0, Math.max(y0 - ey, ey - y1)), dz = Math.max(0, Math.max(z0 - ez, ez - z1)), flat = dx * dx + dz * dz;
        double r = round + 0.05, w = wide + 0.05;
        return flat + dy * dy > r * r || flat > w * w || dy > w;
    }

    static String why() {
        return why;
    }
}
