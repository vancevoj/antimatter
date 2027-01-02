package rip.antimatter.land;

import com.mojang.blaze3d.systems.RenderSystem;
import rip.antimatter.api.ShaderBridge;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.terrain.DistantSurface;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;

/** Where the code of Minecraft 1.21.1 meets distant land. All of it on the render thread. */
public final class LandHooks {
    private static final Matrix4f both = new Matrix4f(), turned = new Matrix4f(), projected = new Matrix4f();
    /** The game's fog is the ordinary one that hides the end of the world: not water, lava, blindness or a boss. */
    private static boolean clear;
    /** Somebody has switched the fog off: then the land has none either. */
    private static boolean none;
    private static Land.LandFrame frame;
    private static Vec3 eye = Vec3.ZERO;
    private static double perBlock;

    private LandHooks() {
    }

    /** The fog that hides the edge of the real chunks moves to the edge of the land. */
    public static void fog(Camera camera, FogRenderer.FogMode mode, float distance) {
        if (mode != FogRenderer.FogMode.FOG_TERRAIN) return;
        // What mods and data packs have made of the fog is in these numbers already. Thick fog of any kind ends well before the chunks do.
        float from = RenderSystem.getShaderFogStart(), to = RenderSystem.getShaderFogEnd();
        clear = camera.getFluidInCamera() == FogType.NONE && to >= distance * .75f;
        none = from >= distance * 2;
        if (!clear || none || !Land.showing()) return;
        RenderSystem.setShaderFogStart(start());
        RenderSystem.setShaderFogEnd(end());
    }

    private static float start() {
        return Land.end() * LandWish.fogStart(.45f, Config.landFog);
    }

    private static float end() {
        return Land.end() * LandWish.fogEnd(Config.landFog);
    }

    /** Before the first solid blocks: what is to be drawn, and finished pieces go to the graphics card. */
    public static void prepare(Camera camera, Matrix4f turn, Matrix4f projection, List<SectionRenderDispatcher.RenderSection> sections) {
        Minecraft mc = Minecraft.getInstance();
        eye = camera.getPosition();
        int chunks = mc.options.getEffectiveRenderDistance();
        double lines = mc.getMainRenderTarget().height / 2., usual = LandScope.usual(projection.m11(), mc.options.fov().get()) * lines;
        perBlock = projection.m11() * lines;
        LandDraw.farther(both.set(projection)); // what is in view of the land, not only of the game
        both.mul(turn);
        turned.set(turn);
        projected.set(projection);
        frame = Land.frame(eye.x, eye.y, eye.z, camera.getLookVector().x(), camera.getLookVector().z(), both, perBlock, usual, chunks * 16, window(sections, eye, chunks));
    }

    /** After the solid blocks, before creatures, water and clouds. */
    public static void draw() {
        Land.LandFrame f = frame;
        if (f == null || !clear || ShaderBridge.packActive()) return; // a pack takes the picture instead
        frame = null;
        try {
            f.draw().draw(f, turned, projected, eye.x, eye.y, eye.z, perBlock, none ? LandDraw.fog(1e9f, 2e9f) : LandDraw.fog(start(), end()), LandDraw.unseen() && over(eye));
        } catch (Throwable t) {
            Land.failed(t);
        }
        DistantSurface.landDrawn();
    }

    /** {@link #draw} will put land into the picture of this frame. */
    public static boolean coming() {
        return frame != null && clear && Feature.DISTANT_LAND.on() && !ShaderBridge.packActive();
    }

    /** See {@link rip.antimatter.api.LandBridge#picture}. */
    public static int[] picture() {
        Land.LandFrame f = frame;
        frame = null;
        if (f == null || !clear) return null;
        try {
            return f.draw().picture(f, turned, projected, eye.x, eye.y, eye.z, perBlock);
        } catch (Throwable t) {
            Land.failed(t);
            return null;
        }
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
        int bottom = level.getMinBuildHeight();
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
            BlockPos o = sections.get(i).getOrigin();
            double dx = o.getX() - eye.x, dz = o.getZ() - eye.z;
            int cx = o.getX() >> 4, cz = o.getZ() >> 4;
            boolean last = (dx + 8) * (dx + 8) + (dz + 8) * (dz + 8) >= edge * edge * 256
                    || !mask.get(cx, cz) || !mask.get(cx - 1, cz) || !mask.get(cx + 1, cz) || !mask.get(cx, cz - 1) || !mask.get(cx, cz + 1);
            if (last) out |= LandWindow.over(dx, dz, dx + 16, dz + 16);
        }
        return LandWindow.wider(out);
    }
}
