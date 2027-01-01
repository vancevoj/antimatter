package ee.vance.antimatter.fx;

import ee.vance.antimatter.gl.GL;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

import java.nio.FloatBuffer;

/** Thick clouds. Both passes share a buffer. Round each position in cloud space before the camera transform. */
public final class Clouds {
    private static final int BOTTOM = 0, TOP = 1, X = 2, Z = 3;
    private static final int[] first = new int[4], count = new int[4];
    private static int buffer;
    private static FloatBuffer data;
    private static int n;
    private static float lastX, lastY, lastZ;

    private Clouds() {
    }

    private static void put(float x, float y, float z, float u, float v) {
        data.put(x).put(y).put(z).put(u * 0.00390625F).put(v * 0.00390625F);
        n++;
    }

    private static void build(float fx, float height, float fz) {
        if (buffer == 0) {
            buffer = GL15.glGenBuffers();
            data = BufferUtils.createFloatBuffer(2048 * 4 * 5);
        }
        n = 0;
        data.clear();
        lastX = fx;
        lastY = height;
        lastZ = fz;
        final float e = 9.765625E-4F;
        for (int part = 0; part < 4; part++) {
            first[part] = n;
            for (int a = -3; a <= 4; a++) for (int b = -3; b <= 4; b++) {
                float u0 = a * 8, v0 = b * 8, x = u0 - fx, z = v0 - fz;
                if (part == BOTTOM || part == TOP) {
                    float y = part == TOP ? height + 4 - e : height;
                    put(x, y, z + 8, u0, v0 + 8);
                    put(x + 8, y, z + 8, u0 + 8, v0 + 8);
                    put(x + 8, y, z, u0 + 8, v0);
                    put(x, y, z, u0, v0);
                } else if (part == X) {
                    for (int side = 0; side < 2; side++) if (side == 0 ? a > -1 : a <= 1) for (int k = 0; k < 8; k++) {
                        float at = side == 0 ? x + k : x + k + 1 - e, u = u0 + k + .5F;
                        put(at, height, z + 8, u, v0 + 8);
                        put(at, height + 4, z + 8, u, v0 + 8);
                        put(at, height + 4, z, u, v0);
                        put(at, height, z, u, v0);
                    }
                } else {
                    for (int side = 0; side < 2; side++) if (side == 0 ? b > -1 : b <= 1) for (int k = 0; k < 8; k++) {
                        float at = side == 0 ? z + k : z + k + 1 - e, v = v0 + k + .5F;
                        put(x, height + 4, at, u0, v);
                        put(x + 8, height + 4, at, u0 + 8, v);
                        put(x + 8, height, at, u0 + 8, v);
                        put(x, height, at, u0, v);
                    }
                }
            }
            count[part] = n - first[part];
        }
        data.flip();
        GL.glBindBuffer(34962, buffer);
        GL15.glBufferData(34962, data, 35040);
    }

    /** x, z: where the camera is inside its cell; y: height of the clouds above it; u, v: its place in the cloud picture; one pass of all sides. */
    public static void draw(float x, float y, float z, float u, float v, float r, float g, float b) {
        if (buffer == 0 || x != lastX || y != lastY || z != lastZ) build(x, y, z);
        else GL.glBindBuffer(34962, buffer);
        GL.glMatrixMode(5890);
        GL.glPushMatrix();
        GL.glTranslatef(u, v, 0);
        GL.glMatrixMode(5888);
        GL11.glEnableClientState(32884);
        GL11.glEnableClientState(32888);
        GL11.glVertexPointer(3, 5126, 20, 0L);
        GL11.glTexCoordPointer(2, 5126, 20, 12L);
        if (y > -5) part(BOTTOM, r * .7F, g * .7F, b * .7F);
        if (y <= 5) part(TOP, r, g, b);
        part(X, r * .9F, g * .9F, b * .9F);
        part(Z, r * .8F, g * .8F, b * .8F);
        GL11.glDisableClientState(32888);
        GL11.glDisableClientState(32884);
        GL15.glBindBuffer(34962, 0);
        GL.drawn();
        GL.glMatrixMode(5890);
        GL.glPopMatrix();
        GL.glMatrixMode(5888);
    }

    private static void part(int p, float r, float g, float b) {
        GL.glColor4f(shade(r), shade(g), shade(b), 204 / 255F); // 0.8 as the byte the game makes of it
        GL.sync();
        GL11.glDrawArrays(7, first[p], count[p]);
    }

    /** Colors of vertices are whole bytes, cut off. */
    private static float shade(float c) { return ((int) (c * 255) & 255) / 255F; }
}
