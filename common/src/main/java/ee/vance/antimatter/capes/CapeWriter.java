package ee.vance.antimatter.capes;

import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.vance.antimatter.model.FastModel;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

/**
 * Writes a bent cape the way the game writes its box: the same six sides, the same places in the picture (outside,
 * inside, edges), only cut into rows. Corners that rows share are turned into the world once, and into the game's own
 * buffer they go without a call per corner, as other models do (model/FastModel). One per drawing thread.
 */
public final class CapeWriter {
    private static final int OUT = 0, IN = 1, LEFT = 2, RIGHT = 3;

    public final CapeMesh mesh = new CapeMesh();
    /** Per edge between rows the ways out of it, into it and to both sides, then up at the top and down at the end. */
    private final float[] at = new float[mesh.corner.length], way = new float[((CapeMesh.NEAR + 1) * 4 + 2) * 3];
    private final int[] packed = new int[way.length / 3];
    private VertexConsumer out;
    private int light, overlay, color, abgr;
    private long to;

    /** The pose is that of the frame the mesh was laid out in, in blocks: a pixel is a sixteenth of one. */
    public void write(Matrix4f pose, Matrix3f normal, VertexConsumer out, int light, int overlay, int color) {
        int rows = mesh.rows, ends = (rows + 1) * 4;
        float[] c = mesh.corner, f = mesh.facing;
        float a = pose.m00() / 16, b = pose.m10() / 16, d = pose.m20() / 16, e = pose.m01() / 16, g = pose.m11() / 16, h = pose.m21() / 16, i = pose.m02() / 16, j = pose.m12() / 16, k = pose.m22() / 16;
        float x = pose.m30(), y = pose.m31(), z = pose.m32();
        for (int n = 0, last = (rows + 1) * 12; n < last; n += 3) {
            float px = c[n], py = c[n + 1], pz = c[n + 2];
            at[n] = a * px + b * py + d * pz + x;
            at[n + 1] = e * px + g * py + h * pz + y;
            at[n + 2] = i * px + j * py + k * pz + z;
        }
        for (int r = 0, n = 0; r <= rows; r++, n += 6) {
            turn(normal, f[n], f[n + 1], f[n + 2], r * 4 + OUT, true);
            turn(normal, f[n + 3], f[n + 4], f[n + 5], r * 4 + LEFT, true);
        }
        // along the cape: out of the back x sideways
        int n = rows * 6;
        turn(normal, f[2] * f[4] - f[1] * f[5], f[0] * f[5] - f[2] * f[3], f[1] * f[3] - f[0] * f[4], ends, false);
        turn(normal, f[n + 1] * f[n + 5] - f[n + 2] * f[n + 4], f[n + 2] * f[n + 3] - f[n] * f[n + 5], f[n] * f[n + 4] - f[n + 1] * f[n + 3], ends + 1, false);
        this.out = out;
        this.light = light;
        this.overlay = overlay;
        this.color = color;
        abgr = color & 0xFF00FF00 | (color & 255) << 16 | color >> 16 & 255;
        to = FastModel.room(out, rows * 16 + 8);
        corner(0, 2, 11, 0, ends);
        corner(0, 3, 1, 0, ends);
        corner(0, 1, 1, 1, ends);
        corner(0, 0, 11, 1, ends);
        corner(rows, 0, 21, 1, ends + 1);
        corner(rows, 1, 11, 1, ends + 1);
        corner(rows, 3, 11, 0, ends + 1);
        corner(rows, 2, 21, 0, ends + 1);
        float high = 16F / rows;
        for (int r = 0; r < rows; r++) {
            float v0 = 1 + r * high, v1 = v0 + high;
            int w0 = r * 4, w1 = w0 + 4;
            corner(r, 1, 1, v0, w0 + LEFT);
            corner(r, 3, 0, v0, w0 + LEFT);
            corner(r + 1, 3, 0, v1, w1 + LEFT);
            corner(r + 1, 1, 1, v1, w1 + LEFT);
            corner(r, 0, 11, v0, w0 + OUT);
            corner(r, 1, 1, v0, w0 + OUT);
            corner(r + 1, 1, 1, v1, w1 + OUT);
            corner(r + 1, 0, 11, v1, w1 + OUT);
            corner(r, 2, 12, v0, w0 + RIGHT);
            corner(r, 0, 11, v0, w0 + RIGHT);
            corner(r + 1, 0, 11, v1, w1 + RIGHT);
            corner(r + 1, 2, 12, v1, w1 + RIGHT);
            corner(r, 3, 22, v0, w0 + IN);
            corner(r, 2, 12, v0, w0 + IN);
            corner(r + 1, 2, 12, v1, w1 + IN);
            corner(r + 1, 3, 22, v1, w1 + IN);
        }
        this.out = null;
    }

    /** One corner: the row's edge, which of its four, the place in the picture, which way it faces. */
    private void corner(int row, int corner, float u, float v, int facing) {
        int n = row * 12 + corner * 3;
        long p = to;
        if (p != 0) {
            MemoryUtil.memPutFloat(p, at[n]);
            MemoryUtil.memPutFloat(p + 4, at[n + 1]);
            MemoryUtil.memPutFloat(p + 8, at[n + 2]);
            MemoryUtil.memPutInt(p + 12, abgr);
            MemoryUtil.memPutFloat(p + 16, u / 64);
            MemoryUtil.memPutFloat(p + 20, v / 32);
            MemoryUtil.memPutInt(p + 24, overlay);
            MemoryUtil.memPutInt(p + 28, light);
            MemoryUtil.memPutInt(p + 32, packed[facing]);
            to = p + 36;
            return;
        }
        int w = facing * 3;
        out.addVertex(at[n], at[n + 1], at[n + 2], color, u / 64, v / 32, overlay, light, way[w], way[w + 1], way[w + 2]);
    }

    /** Turns a direction into the world, as entry n and, with both, its opposite as n + 1. */
    private void turn(Matrix3f m, float x, float y, float z, int n, boolean both) {
        float a = m.m00() * x + m.m10() * y + m.m20() * z, b = m.m01() * x + m.m11() * y + m.m21() * z, c = m.m02() * x + m.m12() * y + m.m22() * z;
        float one = a * a + b * b + c * c, less = Math.abs(one - 1) < 1e-4F || one == 0 ? 1 : 1 / (float) Math.sqrt(one);
        put(n, a * less, b * less, c * less);
        if (both) put(n + 1, -a * less, -b * less, -c * less);
    }

    private void put(int n, float x, float y, float z) {
        way[n * 3] = x;
        way[n * 3 + 1] = y;
        way[n * 3 + 2] = z;
        packed[n] = small(x) | small(y) << 8 | small(z) << 16;
    }

    /** As the game's own buffer keeps a direction. */
    private static int small(float x) {
        return (int) (ee.vance.antimatter.plain.Old.clamp(x, -1, 1) * 127) & 255;
    }
}
