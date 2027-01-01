package ee.vance.antimatter.fx;

import ee.vance.antimatter.gl.Sink;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.culling.ClippingHelperImpl;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Squares that face the camera, thousands of them: only the ones in view, without objects, with one light lookup per block. */
public final class Particles {
    private static float[][] planes;
    private static final int[] V = new int[28];
    // the light of blocks asked for in this frame
    private static final int SIZE = 1 << 10;
    private static final long[] at = new long[SIZE];
    private static final int[] light = new int[SIZE], when = new int[SIZE];
    private static int frame;

    private Particles() {
    }

    /** Around ParticleManager.renderParticles. */
    public static void begin() {
        planes = ClippingHelperImpl.getInstance().frustum;
        frame++;
    }

    public static void end() { planes = null; }

    /** The light of the block a particle is in, or -1: ask the game. */
    public static int light(World w, double x, double y, double z) {
        if (planes == null) return -1;
        int bx = floor(x), by = floor(y), bz = floor(z);
        long k = (long) (bx & 0x3FFFFFF) << 38 | (long) (bz & 0x3FFFFFF) << 12 | by & 0xFFF;
        int i = (int) (k * 0x9E3779B97F4A7C15L >>> 54);
        if (when[i] == frame && at[i] == k) return light[i];
        BlockPos p = new BlockPos(bx, by, bz);
        when[i] = frame;
        at[i] = k;
        return light[i] = w.isBlockLoaded(p) ? w.getCombinedLight(p, 0) : 0;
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

    /** The four corners as Particle.renderParticle writes them: x, y, z of the middle; a and b: the two directions across. */
    public static void square(BufferBuilder to, float x, float y, float z, float s, float rx, float rz, float ryz, float rxy, float rxz, float u0, float u1, float v0, float v1, float r, float g, float b, float a, int light) {
        int[] v = V;
        Sink o = (Sink) to;
        double ox = o.am$x(), oy = o.am$y(), oz = o.am$z();
        int color = (int) (r * 255F) & 255 | ((int) (g * 255F) & 255) << 8 | ((int) (b * 255F) & 255) << 16 | (int) (a * 255F) << 24;
        corner(v, 0, x + (double) (-rx * s - rxy * s) + ox, y + (double) (-rz * s) + oy, z + (double) (-ryz * s - rxz * s) + oz, u1, v1, color, light);
        corner(v, 7, x + (double) (-rx * s + rxy * s) + ox, y + (double) (rz * s) + oy, z + (double) (-ryz * s + rxz * s) + oz, u1, v0, color, light);
        corner(v, 14, x + (double) (rx * s + rxy * s) + ox, y + (double) (rz * s) + oy, z + (double) (ryz * s + rxz * s) + oz, u0, v0, color, light);
        corner(v, 21, x + (double) (rx * s - rxy * s) + ox, y + (double) (-rz * s) + oy, z + (double) (ryz * s - rxz * s) + oz, u0, v1, color, light);
        o.am$put(v, 28);
    }

    private static void corner(int[] v, int i, double x, double y, double z, float u, float t, int color, int light) {
        v[i] = Float.floatToRawIntBits((float) x);
        v[i + 1] = Float.floatToRawIntBits((float) y);
        v[i + 2] = Float.floatToRawIntBits((float) z);
        v[i + 3] = Float.floatToRawIntBits(u);
        v[i + 4] = Float.floatToRawIntBits(t);
        v[i + 5] = color;
        v[i + 6] = light;
    }
}
