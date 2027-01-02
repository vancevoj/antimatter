package rip.antimatter.capes;

import org.lwjgl.opengl.GL11;

/** Match the texture and winding of the six faces of a cape. Rows share edge normals. */
public final class CapeWriter {
    private static final int OUT = 0, IN = 1, LEFT = 2, RIGHT = 3;
    public final CapeMesh mesh = new CapeMesh();
    private final float[] way = new float[((CapeMesh.NEAR + 1) * 4 + 2) * 3];

    public void write() {
        int rows = mesh.rows, ends = (rows + 1) * 4;
        float[] f = mesh.facing;
        for (int r = 0, n = 0; r <= rows; r++, n += 6) {
            turn(f[n], f[n + 1], f[n + 2], r * 4 + OUT, true);
            turn(f[n + 3], f[n + 4], f[n + 5], r * 4 + LEFT, true);
        }
        // along the cape: out of the back x sideways
        int n = rows * 6;
        turn(f[2] * f[4] - f[1] * f[5], f[0] * f[5] - f[2] * f[3], f[1] * f[3] - f[0] * f[4], ends, false);
        turn(f[n + 1] * f[n + 5] - f[n + 2] * f[n + 4], f[n + 2] * f[n + 3] - f[n] * f[n + 5], f[n] * f[n + 4] - f[n + 1] * f[n + 3], ends + 1, false);
        GL11.glBegin(GL11.GL_QUADS);
        try {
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
        } finally { GL11.glEnd(); }
    }

    private void corner(int row, int corner, float u, float v, int facing) {
        int n = row * 12 + corner * 3, w = facing * 3;
        GL11.glNormal3f(way[w], way[w + 1], way[w + 2]);
        GL11.glTexCoord2f(u / 64, v / 32);
        GL11.glVertex3f(mesh.corner[n] / 16, mesh.corner[n + 1] / 16, mesh.corner[n + 2] / 16);
    }

    private void turn(float a, float b, float c, int n, boolean both) {
        float one = a * a + b * b + c * c, less = Math.abs(one - 1) < 1e-4F || one == 0 ? 1 : 1 / (float) Math.sqrt(one);
        put(n, a * less, b * less, c * less);
        if (both) put(n + 1, -a * less, -b * less, -c * less);
    }

    private void put(int n, float x, float y, float z) {
        way[n * 3] = x;
        way[n * 3 + 1] = y;
        way[n * 3 + 2] = z;
    }
}
