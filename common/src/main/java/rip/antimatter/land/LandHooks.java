package rip.antimatter.land;

import rip.antimatter.api.ShaderBridge;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.List;

/** Where the code of Minecraft 26.4.1 meets distant land. */
public final class LandHooks {
    private static final Matrix4f both = new Matrix4f(), turned = new Matrix4f(), projected = new Matrix4f();
    /** The game's fog is the ordinary one that hides the end of the world: not water, lava, blindness or a boss. */
    private static volatile boolean clear;
    private static LandDraw.Fog fog;
    private static Land.LandFrame frame;
    private static Camera camera;
    private static Vec3 eye = Vec3.ZERO;
    private static double perBlock;

    private LandHooks() {
    }

    /** The fog that hides the edge of the real chunks moves to the edge of the land, and the haze of the air gets as much thinner. */
    public static void fog(FogData fog, Vector4f colour, int chunks) {
        clear = fog.environmentalEnd >= chunks * 16 * .9f && !Minecraft.getInstance().gui.getBossOverlay().shouldCreateWorldFog();
        if (clear && Land.showing()) {
            int percent = rip.antimatter.core.Config.landFog;
            float up = Land.up(), end = Land.end() * LandWish.fogEnd(percent), thinner = Math.max(1, Land.end() * .96f / 1024) * LandWish.clearer(percent);
            fog.renderDistanceStart = Land.end() * LandWish.fogStart(.6f, percent);
            fog.renderDistanceEnd = end;
            fog.environmentalStart = fog.environmentalStart * thinner + up;
            fog.environmentalEnd *= thinner;
        }
        LandHooks.fog = new LandDraw.Fog(colour.x, colour.y, colour.z, fog.renderDistanceStart, fog.renderDistanceEnd, fog.environmentalStart, fog.environmentalEnd);
    }

    /** The world of a frame begins: from where it is seen. */
    public static void from(Camera camera, Matrix4f turn, Matrix4f projection) {
        LandHooks.camera = camera;
        turned.set(turn);
        projected.set(projection);
    }

    /** Before the first solid blocks: what is to be drawn, and finished pieces go to the graphics card. */
    public static void prepare() {
        frame = null;
        Camera c = camera;
        if (c == null) return;
        camera = null;
        Minecraft mc = Minecraft.getInstance();
        eye = c.position();
        int chunks = mc.options.getEffectiveRenderDistance();
        double lines = mc.getMainRenderTarget().height / 2., usual = LandScope.usual(projected.m11(), mc.options.fov().get()) * lines;
        perBlock = projected.m11() * lines;
        LandDraw.farther(both.set(projected)); // what is in view of the land, not only of the game
        both.mul(turned);
        var look = c.forwardVector();
        frame = Land.frame(eye.x, eye.y, eye.z, look.x(), look.z(), both, perBlock, usual, chunks * 16, window(mc.levelRenderer.getVisibleSections(), eye, chunks));
    }

    /** After the solid blocks, before creatures, water and clouds. */
    public static void draw() {
        Land.LandFrame f = frame;
        if (f == null || !clear || fog == null || ShaderBridge.packActive()) return; // a pack takes the picture instead
        frame = null;
        if (f.list().size == 0 && f.closes() == 0) return;
        try {
            f.draw().draw(f, turned, projected, eye.x, eye.y, eye.z, perBlock, fog);
        } catch (Throwable t) {
            Land.failed(t);
        }
    }

    /** See {@link rip.antimatter.api.LandBridge#picture}. */
    public static int[] picture() {
        return null;
    }

    /** For {@link rip.antimatter.api.LandBridge}. */
    public static Object picturesOf() {
        return LandWorld.picturesOf();
    }

    public static rip.antimatter.api.LandBridge.Skins skins(Object of) {
        return LandSheet.make(of, LandWorld::picture);
    }

    public static int[] blocks() {
        return LandWorld.BLOCKS;
    }

    /** Whoever is well above the ground looks over the real chunks to the land, not through one of their sections. */
    private static boolean over(Vec3 eye) {
        var level = Minecraft.getInstance().level;
        return level == null || eye.y > level.getHeight(Heightmap.Types.WORLD_SURFACE, (int) Math.floor(eye.x), (int) Math.floor(eye.z)) + 24;
    }

    private static long empty;
    private static int emptyX, emptyZ, emptyFor;

    /** Asked once in a while only: whole chunks do not come and go from frame to frame. */
    private static long empty(Vec3 eye, int chunks) {
        var level = Minecraft.getInstance().level;
        int x = (int) Math.floor(eye.x) >> 4, z = (int) Math.floor(eye.z) >> 4;
        if (--emptyFor > 0 && x == emptyX && z == emptyZ) return empty;
        emptyFor = 20;
        emptyX = x;
        emptyZ = z;
        int bottom = level.getMinY();
        return empty = LandWindow.empty(eye.x, eye.z, (chunks - 1.5) * 16, (bx, bz) -> level.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz) <= bottom);
    }

    /** The directions in which a section at the edge of the real chunks can be seen. */
    private static long window(List<SectionRenderDispatcher.RenderSection> sections, Vec3 eye, int chunks) {
        LandMask mask = Land.mask();
        int n = sections.size();
        // So many sections are only in view in the open. None at all: another renderer (Sodium) keeps the list.
        if (mask == null || n == 0 || n > 2048 || over(eye)) return LandWindow.ALL;
        long out = empty(eye, chunks);
        double edge = chunks - 2.5;
        for (int i = n - 1; i >= 0 && out != LandWindow.ALL; i--) {
            BlockPos o = sections.get(i).getRenderOrigin();
            double dx = o.getX() - eye.x, dz = o.getZ() - eye.z;
            int cx = o.getX() >> 4, cz = o.getZ() >> 4;
            boolean last = (dx + 8) * (dx + 8) + (dz + 8) * (dz + 8) >= edge * edge * 256
                    || !mask.get(cx, cz) || !mask.get(cx - 1, cz) || !mask.get(cx + 1, cz) || !mask.get(cx, cz - 1) || !mask.get(cx, cz + 1);
            if (last) out |= LandWindow.over(dx, dz, dx + 16, dz + 16);
        }
        return LandWindow.wider(out);
    }
}
