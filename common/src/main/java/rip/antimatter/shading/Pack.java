package rip.antimatter.shading;

import java.nio.file.Path;

/** Optional client add-on. The game supplies one snapshot on its render thread. */
public abstract class Pack {
    public double x, y, z;
    public float sunAngle, rain, nightVision, blindness;
    /** Nonzero while distant tiles share a file pack's light and depth buffers. */
    public int landRange;
    public boolean sharedDepth() { return false; }

    public int distance, blockLight, skyLight, medium;
    public final float[] still = new float[4], flow = new float[4];
    public Object world;

    // Optional file pack inputs. Older add-ons continue to receive the original snapshot.
    public long dayTime;
    public int atlas, atlasWidth, atlasHeight, biome, heldLight, heldItem;
    public float skyRed, skyGreen, skyBlue, brightness, thunder, temperature, rainfall;
    public boolean sneaking, sprinting, grounded;
    public String itemName;

    public boolean external() { return false; }
    public boolean vertexData() { return false; }
    public boolean oldLighting() { return true; }
    public boolean separateAo() { return false; }
    /** The low sixteen bits are the pack ID, bit 16 identifies a liquid and bit 17 a crossed plant. */
    public int material(float u, float v) { return 0; }
    public void sprites(java.util.Map<String, float[]> regions) {}
    public void stage(String program, int stage) {}
    public void terrain(boolean translucent, int layer) { terrain(translucent); }

    public interface Device {
        void sync();
        default short[] lamps(Object world, int x, int y, int z) { return null; }
        default int terrainRevision() { return -1; }
        default boolean cast(double x, double y, double z, int reach) { return false; }
        void program(int name);
        default void rebuild() {}
        default void projection(java.nio.FloatBuffer matrix) {}
        default boolean cast(double x, double y, double z, int reach, java.nio.FloatBuffer view, java.nio.FloatBuffer projection) {
            return false;
        }
    }

    public abstract void setup(Path config, Device device);
    public abstract String name();
    public abstract boolean enabled();
    /** Optional client screen. Object keeps the renderer independent of a loader's game names. */
    public Object screen(Object parent) { return null; }

    public void toggle() { next(); }
    public abstract void next();
    public abstract void reload();
    /** Earlier fixed-function add-ons offered a single preset and keep their two controls. */
    public String quality() { return null; }
    public void nextQuality() {}

    public String notice() { return ""; }
    public void notice(rip.antimatter.early.Glow.Canvas pen, int width) {}
    /** Return false to leave worlds without daylight to the game on older add-ons. */
    public boolean environment(int dimension, int lightmap) { return dimension == 0; }

    public abstract boolean begin();
    public abstract boolean clouds();
    public abstract void sky();
    /** The caster is used synchronously while this frame's shadow map is bound. */
    public void distantShadows(java.util.function.IntBinaryOperator caster, int revision) { }
    /** For the packed distant mesh. Return the origin uniform or -1 to use the client fallback. */
    public int distant(boolean water) { return -1; }
    /** Indexed by block atlas UVs. Clients without a material map use the water rectangles. */
    public void materials(int width, int height, byte[] ids) {}
    public abstract void terrain(boolean translucent);
    public abstract void endTerrain();
    public abstract void finish();
    public abstract void close();
}
