package rip.antimatter.shading;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Log;
import rip.antimatter.gl.GL;
import org.lwjgl.opengl.GL20;

/** No game, file or OpenGL work per frame without the optional add-on. */
public final class Shaders {
    private static String problem;
    private static final Pack PACK = load();
    private static boolean failed, frame, layer, daylight;

    private Shaders() {}

    private static Pack load() {
        if (Boolean.getBoolean("antimatter.safe") || Shaders.class.getResource("/antimatter-addons/antimatter_shaders.properties") == null) return null;
        try {
            Pack p = Class.forName("rip.antimatter.shaders.LegacyRenderer").asSubclass(Pack.class).newInstance();
            p.setup(Config.directory(), new Pack.Device() {
                private final LampBlocks blocks = new LampBlocks();
                @Override public short[] lamps(Object world, int x, int y, int z) { return blocks.read(world, x, y, z); }
                @Override public int terrainRevision() { return rip.antimatter.terrain.Store.version; }
                @Override public boolean cast(double x, double y, double z, int reach) {
                    return rip.antimatter.terrain.Land.cast(x, y, z, reach);
                }
                @Override public void projection(java.nio.FloatBuffer matrix) {
                    if (Feature.GL.on()) {
                        GL.glMatrixMode(5889);
                        GL.glLoadMatrix(matrix);
                        GL.glMatrixMode(5888);
                        GL.sync();
                    } else {
                        org.lwjgl.opengl.GL11.glMatrixMode(5889);
                        org.lwjgl.opengl.GL11.glLoadMatrix(matrix);
                        org.lwjgl.opengl.GL11.glMatrixMode(5888);
                    }
                }
                @Override public void rebuild() {
                    net.minecraft.client.Minecraft game = net.minecraft.client.Minecraft.getMinecraft();
                    if (game.renderGlobal != null && game.theWorld != null) game.renderGlobal.loadRenderers();
                }
                @Override public boolean cast(double x, double y, double z, int reach,
                                              java.nio.FloatBuffer view, java.nio.FloatBuffer projection) {
                    if (!Feature.GL.on()) return false;
                    sync();
                    GL.glMatrixMode(5889);
                    GL.glPushMatrix();
                    GL.glLoadMatrix(projection);
                    GL.glMatrixMode(5888);
                    GL.glPushMatrix();
                    GL.glLoadMatrix(view);
                    try {
                        sync();
                        return cast(x, y, z, reach);
                    } finally {
                        GL.glPopMatrix();
                        GL.glMatrixMode(5889);
                        GL.glPopMatrix();
                        GL.glMatrixMode(5888);
                        sync();
                    }
                }
                @Override public void sync() { if (Feature.GL.on()) GL.sync(); }
                @Override public void program(int id) {
                    if (Feature.GL.on()) GL.glUseProgram(id);
                    else GL20.glUseProgram(id);
                }
            });
            return p;
        } catch (LinkageError | Exception t) {
            Log.error("Cannot load Antimatter Shaders", t);
            return null;
        }
    }

    public static String error() { return problem; }

    public static Object screen(Object parent) {
        if (PACK == null) return null;
        try { return PACK.screen(parent); }
        catch (RuntimeException | LinkageError t) { fail(t); return null; }
    }

    public static void materials(int width, int height, byte[] ids) {
        if (PACK == null) return;
        try { PACK.materials(width, height, ids); }
        catch (RuntimeException | LinkageError ex) { fail(ex); }
    }

    static void sprites(int width, int height, java.util.Map<String, float[]> regions) {
        if (PACK == null) return;
        PACK.atlasWidth = width;
        PACK.atlasHeight = height;
        try { PACK.sprites(regions); }
        catch (RuntimeException | LinkageError problem) { fail(problem); }
    }

    public static boolean fileActive() { return frame && PACK.external(); }

    public static void stage(String name, int stage) {
        if (!fileActive()) return;
        try { PACK.stage(name, stage); }
        catch (RuntimeException | LinkageError problem) { fail(problem); }
    }

    public static boolean installed() { return PACK != null; }
    public static boolean active() { return frame; }
    public static String name() { return failed || PACK == null ? "Off" : PACK.name(); }
    public static Pack enabled() { return PACK == null || failed || !PACK.enabled() || rip.antimatter.bench.Bench.inTrial() ? null : PACK; }

    public static String quality() { return PACK == null ? null : PACK.quality(); }

    public static void nextQuality() {
        if (failed || PACK == null || !PACK.enabled() || quality() == null) return;
        try {
            close();
            PACK.nextQuality();
        } catch (RuntimeException | LinkageError ex) { fail(ex); }
    }

    public static void toggle() {
        if (PACK == null) return;
        try {
            close();
            PACK.toggle();
            failed = false;
            problem = null;
        } catch (LinkageError | RuntimeException failure) { fail(failure); }
    }

    public static void change(boolean reload) {
        if (!installed()) return;
        try {
            close();
            if (reload) PACK.reload();
            else PACK.next();
            failed = false;
            problem = null;
        } catch (LinkageError | Exception t) { fail(t); }
    }

    private static rip.antimatter.early.Surface pen;
    private static String said = "";
    public static void drawNotice() {
        if (PACK == null || failed) return;
        net.minecraft.client.Minecraft game = net.minecraft.client.Minecraft.getMinecraft();
        if (game.currentScreen != null) return;
        String words = PACK.notice();
        if (words.isEmpty()) { said = ""; return; }
        if (!Feature.THEME_SETTINGS.on()) {
            if (!said.equals(words)) game.ingameGUI.setRecordPlaying(words, false);
            said = words;
            return;
        }
        if (pen == null) pen = new rip.antimatter.early.Surface();
        pen.begin(game);
        try { PACK.notice(pen, pen.guiWidth()); }
        finally { pen.end(); }
    }

    public static void begin(boolean surface) {
        daylight = surface;
        try { frame = PACK.begin(); }
        catch (LinkageError | Exception t) { fail(t); }
    }

    public static boolean sky() {
        if (!frame || !daylight || PACK.external()) return false;
        try { PACK.sky(); return true; }
        catch (LinkageError | Exception t) { fail(t); return false; }
    }

    public static void distantShadows(java.util.function.IntBinaryOperator caster, int revision) {
        if (!frame) return;
        try { PACK.distantShadows(caster, revision); }
        catch (RuntimeException | LinkageError problem) { fail(problem); }
    }

    private static Runnable deferredWater;

    public static boolean sharedDepth() { return frame && PACK.sharedDepth(); }
    public static void water(Runnable draw) { deferredWater = draw; }

    private static void flushWater() {
        Runnable draw = deferredWater;
        deferredWater = null;
        if (draw != null) draw.run();
    }

    public static int distant(boolean water) {
        if (!frame) return -1;
        try {
            int origin = PACK.distant(water);
            layer = origin >= 0;
            return origin;
        } catch (RuntimeException | LinkageError problem) {
            fail(problem);
            return -1;
        }
    }

    public static void terrain(boolean water, int section) {
        if (!frame) return;
        if (water && deferredWater != null) flushWater();
        if (!frame) return;
        try { PACK.terrain(water, section); layer = true; }
        catch (LinkageError | Exception t) { fail(t); }
    }

    public static void endTerrain() {
        if (!layer) return;
        layer = false;
        try { PACK.endTerrain(); }
        catch (LinkageError | Exception t) { fail(t); }
    }

    public static void finish() {
        if (frame && deferredWater != null) flushWater();
        if (!frame) return;
        frame = false;
        try { PACK.finish(); }
        catch (LinkageError | Exception t) { fail(t); }
    }

    public static void fail(Throwable t) {
        failed = true;
        problem = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        Log.error("Shaders stopped. Try Reload in Video Settings.", t);
        close();
    }

    public static void close() {
        if (PACK == null) return;
        deferredWater = null;
        frame = layer = false;
        try { PACK.close(); }
        catch (LinkageError | Exception t) { Log.error("Closing shaders", t); }
        PackVertices.release();
        PACK.world = null;
    }
}
