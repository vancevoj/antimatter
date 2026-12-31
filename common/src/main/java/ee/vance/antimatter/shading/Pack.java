package ee.vance.antimatter.shading;

import java.nio.file.Path;

/** Optional client add-on. The game supplies one snapshot on its render thread. */
public abstract class Pack {
    public double x, y, z;
    public float sunAngle, rain, nightVision, blindness;
    public int distance, blockLight, skyLight, medium;
    public final float[] still = new float[4], flow = new float[4];
    public Object world;

    public interface Device {
        void sync();
        void program(int name);
    }

    public abstract void setup(Path config, Device device);
    public abstract String name();
    public abstract boolean enabled();
    public abstract void next();
    public abstract void reload();
    /** Earlier fixed-function add-ons offered a single preset and keep their two controls. */
    public String quality() { return null; }
    public void nextQuality() {}

    public abstract boolean begin();
    public abstract boolean clouds();
    public abstract void sky();
    public abstract void terrain(boolean translucent);
    public abstract void endTerrain();
    public abstract void finish();
    public abstract void close();
}
