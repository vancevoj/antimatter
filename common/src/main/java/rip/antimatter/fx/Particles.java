package rip.antimatter.fx;

import net.minecraft.client.renderer.culling.ClippingHelperImpl;
import net.minecraft.world.World;

/** Squares that face the camera, thousands of them: only the ones in view, without objects, with one light lookup per block. */
public final class Particles {
    private static float[][] planes;
    // the light of blocks asked for in this frame
    private static final int SIZE = 1 << 10;
    private static final long[] at = new long[SIZE];
    private static final int[] light = new int[SIZE], when = new int[SIZE];
    private static int frame;

    public interface Sink {
        boolean am$particle(float x, float y, float z, float a, float b, float c, float d, float e,
                float u, float v, float right, float bottom);
    }

    private Particles() {
    }

    /** Around EffectRenderer.renderParticles. */
    public static void begin() {
        planes = ClippingHelperImpl.getInstance().frustum;
        frame++;
    }

    public static void end() { planes = null; }

    /** The light of the block a particle is in, or -1: ask the game. */
    public static int light(World w, double x, double y, double z) {
        if (planes == null) return -1;
        int bx = floor(x), by = floor(y), bz = floor(z);
        if (by < 0 || by > 255) return -1;
        long k = (long) (bx & 0x3FFFFFF) << 38 | (long) (bz & 0x3FFFFFF) << 12 | by & 0xFFF;
        int i = (int) (k * 0x9E3779B97F4A7C15L >>> 54);
        if (when[i] == frame && at[i] == k) return light[i];
        when[i] = frame;
        at[i] = k;
        return light[i] = w.blockExists(bx, 0, bz) ? w.getLightBrightnessForSkyBlocks(bx, by, bz, 0) : 0;
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    /** Whether any of a ball can be seen. */
    public static boolean seen(float x, float y, float z, float r) {
        float[][] p = planes;
        if (p != null) for (int i = 0; i < 6; i++) if (p[i][0] * x + p[i][1] * y + p[i][2] * z + p[i][3] < -r) return false;
        return true;
    }
}
