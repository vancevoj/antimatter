package ee.vance.antimatter.shading;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.gl.GL;
import org.lwjgl.opengl.GL20;

/** No game, file or OpenGL work per frame without the optional add-on. */
public final class Shaders {
    private static final Pack PACK = load();
    private static boolean failed, frame, layer;

    private Shaders() {}

    private static Pack load() {
        if (Boolean.getBoolean("antimatter.safe") || Shaders.class.getResource("/antimatter-addons/antimatter_shaders.properties") == null) return null;
        try {
            Pack p = Class.forName("ee.vance.antimatter.shaders.LegacyRenderer").asSubclass(Pack.class).newInstance();
            p.setup(Config.directory(), new Pack.Device() {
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

    public static boolean installed() { return PACK != null; }
    public static boolean active() { return frame; }
    public static String name() { return failed || PACK == null ? "Off" : PACK.name(); }
    public static Pack enabled() { return PACK == null || failed || !PACK.enabled() ? null : PACK; }

    public static String quality() { return PACK == null ? null : PACK.quality(); }

    public static void nextQuality() {
        if (failed || PACK == null || !PACK.enabled() || quality() == null) return;
        try {
            close();
            PACK.nextQuality();
        } catch (RuntimeException | LinkageError ex) { fail(ex); }
    }

    public static void change(boolean reload) {
        if (!installed()) return;
        try {
            close();
            if (reload) PACK.reload();
            else PACK.next();
            failed = false;
        } catch (LinkageError | Exception t) { fail(t); }
    }

    public static void begin() {
        try { frame = PACK.begin(); }
        catch (LinkageError | Exception t) { fail(t); }
    }

    public static boolean sky() {
        if (!frame) return false;
        try { PACK.sky(); return true; }
        catch (LinkageError | Exception t) { fail(t); return false; }
    }

    public static void terrain(boolean water) {
        if (!frame) return;
        try { PACK.terrain(water); layer = true; }
        catch (LinkageError | Exception t) { fail(t); }
    }

    public static void endTerrain() {
        if (!layer) return;
        layer = false;
        try { PACK.endTerrain(); }
        catch (LinkageError | Exception t) { fail(t); }
    }

    public static void finish() {
        if (!frame) return;
        frame = false;
        try { PACK.finish(); }
        catch (LinkageError | Exception t) { fail(t); }
    }

    public static void fail(Throwable t) {
        failed = true;
        Log.error("Shaders stopped. Try Reload in Video Settings.", t);
        close();
    }

    public static void close() {
        if (PACK == null) return;
        frame = layer = false;
        try { PACK.close(); }
        catch (LinkageError | Exception t) { Log.error("Closing shaders", t); }
        PACK.world = null;
    }
}
