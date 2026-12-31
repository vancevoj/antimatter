package ee.vance.antimatter.modern;

import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.SectionPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.entity.BeaconBeamOwner;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BoundingBoxRenderable;

/**
 * Where land is lost in fog completely. While the game draws no sky (the Nether, boss fog, lava, powder snow, blindness,
 * darkness) the empty picture is the fog's own colour, and so is every pixel of land beyond the end of the fog: whether
 * that land is drawn cannot be told. Everything behind it is just as deep in the fog. The few things the game draws
 * without the fog of their place (beams, the world border, charged creepers) switch this off while they are there.
 * Under a sky the same holds with Improved Fog, where land in full fog shows the sky's picture. There an entity or a cloud
 * behind the land would show, so land that may have one behind it stays.
 */
public final class Fog {
    private static final float NEVER = Float.POSITIVE_INFINITY;
    /** The two shapes of the game's fog (fog.glsl): distance to the eye; and the larger of the distances sideways and up or down. */
    static float round = NEVER, wide = NEVER;
    /** Land that reaches higher stays: clouds could be behind it. */
    static float lid = NEVER;
    private static float madeRound = NEVER, madeWide = NEVER;
    private static boolean madeLid;
    private static boolean breaking;
    /** Where this frame's fog ends for the eye, used or not. */
    private static volatile float end = NEVER;
    private static Object airOf;
    /** Frames left in which something shows through fog: a beam or a charged creeper was drawn a moment ago. Any thread. */
    private static volatile int bare;
    private static String why = "not used yet";

    /** Not proven yet, so only on request: under a sky (1: with Improved Fog, 2: also without), and land behind the Nether's fog that waits to be built. */
    private static final int SKY = 0;

    private Fog() {
    }

    /** The world is left. */
    public static void forget() {
        airOf = null;
    }

    /** A beam: its fog counts the depth in the picture, not the distance. */
    public static void beam() {
        bare = 120;
    }

    /** The glow of a charged creeper or an armoured wither is added to the picture, fog colour included. */
    public static void glow(double distanceSquared) {
        if (Math.sqrt(distanceSquared) + 16 > end) bare = 120;
    }

    /** Whether somebody breaks a block: the cracks darken what is there, and close fog can lie before them. */
    public static void cracks(boolean any) {
        breaking = any;
    }

    /** Looks at this frame's fog. Render thread, before the lists of land are made. */
    public static void take(LevelRenderState level, OptionsRenderState options, ClientLevel world, boolean sky) {
        // The world itself is not looked at here: the game thread may be ticking it already (Lane).
        round = wide = lid = NEVER;
        if (!Feature.TERRAIN_FOG_CULL.on()) return;
        if (bare > 0) bare--;
        FogData fog = level.cameraRenderState.fogData;
        end = Math.min(fog.environmentalEnd, fog.renderDistanceEnd);
        why = !FogRenderer.fogEnabled ? "the game's fog is switched off" : sky && SKY < (options.improvedFog ? 1 : 2) ? "the sky is behind the fog" : bare > 0 || world != null && beaming ? "a beam shines through the fog"
                : level.worldBorderRenderState.alpha > 0 ? "the world border is near" : breaking && fog.environmentalEnd < 48 ? "a block is being broken" : ShaderBridge.packActive() ? "a shader pack draws" : null;
        if (why != null) return;
        // Clouds have an end of their own: up to there one could show.
        float clouds = options.cloudStatus != CloudStatus.OFF && ARGB.alpha(level.cloudColor) > 0 ? fog.cloudEnd : 0;
        float least = clouds;
        if (sky) {
            // Land in full fog shows the sky picture of its pixels. Clouds behind it would show without it, and whatever else is out there is drawn in the fog's colour.
            Vec3 eye = level.cameraRenderState.pos;
            if (clouds > 0) lid = (float) Math.min(eye.y, level.cloudHeight);
            least = world == null ? NEVER : far;
        }
        round = whole(Math.max(fog.environmentalEnd, least));
        wide = whole(Math.max(fog.renderDistanceEnd, least));
    }

    private static boolean beaming;

    /** At the end of reading a frame, on the game thread: what of the world the fog has to know. */
    public static void look(ClientLevel world, Vec3 eye) {
        if (world == null || !Feature.TERRAIN_FOG_CULL.on()) return;
        beaming = beams(world);
    }

    private static float far;

    /** In whole blocks, rounded up, so that a fog that closes in slowly does not ask for new lists in every frame. */
    private static float whole(float end) {
        return end >= 0 && end < 1 << 20 ? (float) Math.ceil(end + 0.01F) : NEVER;
    }

    private static boolean beams(ClientLevel world) {
        for (BlockEntity b : world.getGloballyRenderedBlockEntities()) {
            if (b instanceof BeaconBeamOwner o ? !o.getBeamSections().isEmpty() : !(b instanceof BoundingBoxRenderable)) return true;
        }
        return false;
    }

    // ---- land that was never built and lies far behind the fog waits
    private static double reach = Double.POSITIVE_INFINITY, eyeX, eyeY, eyeZ;

    /**
     * Once a frame, before the sections to build are looked for: how far away one has to be to wait. Only the fog that
     * belongs to the dimension itself counts, because any other can be gone from one moment to the next. True when the
     * answer for some section may be another than before: the camera moved on, or the fog changed.
     */
    static boolean waiting() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel world = mc.level;
        double r = Double.POSITIVE_INFINITY;
        if (world != airOf) {
            airOf = world;
        }
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        if (r == reach && (r == Double.POSITIVE_INFINITY || eye.distanceToSqr(eyeX, eyeY, eyeZ) < 16)) return false;
        reach = r;
        eyeX = eye.x;
        eyeY = eye.y;
        eyeZ = eye.z;
        return true;
    }

    /** Whether a section, never built so far, can wait: all of it lies far behind the fog. */
    public static boolean waits(long section) {
        if (reach == Double.POSITIVE_INFINITY) return false;
        double x = Math.max(Math.abs(SectionPos.sectionToBlockCoord(SectionPos.x(section)) + 8 - eyeX) - 8, 0), y = Math.max(Math.abs(SectionPos.sectionToBlockCoord(SectionPos.y(section)) + 8 - eyeY) - 8, 0),
                z = Math.max(Math.abs(SectionPos.sectionToBlockCoord(SectionPos.z(section)) + 8 - eyeZ) - 8, 0);
        return x * x + y * y + z * z > reach * reach;
    }

    static boolean any() {
        return round != NEVER || wide != NEVER;
    }

    /** True when the ends are others than the last list was made for. */
    static boolean moved() {
        if (round == madeRound && wide == madeWide && (lid == NEVER) == madeLid) return false;
        madeRound = round;
        madeWide = wide;
        madeLid = lid == NEVER;
        return true;
    }
}
