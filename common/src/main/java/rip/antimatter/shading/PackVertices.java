package rip.antimatter.shading;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/** The old block format omits a normal, tangent and sprite centre. Recover them
 * once per uploaded quad for a file pack, without changing the ordinary stride. */
public final class PackVertices {
    public static final int STRIDE = 52;
    private static final int BLOCK = 28;
    private static ByteBuffer scratch;
    private static boolean bound;

    private static volatile boolean required;

    private PackVertices() {}

    public static boolean required() { return required; }

    static void require() {
        // Display lists cannot carry the custom attributes or replay shadow geometry.
        required = true;
        rip.antimatter.terrain.Sections.requestRebuild();
    }

    static void release() {
        if (!required) return;
        required = false;
        scratch = null;
        net.minecraft.client.Minecraft game = net.minecraft.client.Minecraft.getMinecraft();
        if (game != null && game.gameSettings != null && !game.gameSettings.useVbo)
            rip.antimatter.terrain.Sections.requestRebuild();
    }

    public static ByteBuffer expand(ByteBuffer data, int count) {
        Pack pack = Shaders.enabled();
        if (pack == null || !pack.vertexData() || count % 4 != 0 || data.order() != ByteOrder.nativeOrder()) return null;
        boolean old = pack.oldLighting(), separate = pack.separateAo();
        int size = Math.multiplyExact(count, STRIDE);
        if (scratch == null || scratch.capacity() < size) scratch = BufferUtils.createByteBuffer(Math.max(1 << 16, size));
        ByteBuffer out = scratch;
        out.clear();
        for (int i = 0; i < count * BLOCK; i += 4 * BLOCK) {
            float x = data.getFloat(i), y = data.getFloat(i+4), z = data.getFloat(i+8);
            float ax = data.getFloat(i+BLOCK)-x, ay = data.getFloat(i+BLOCK+4)-y, az = data.getFloat(i+BLOCK+8)-z;
            float bx = data.getFloat(i+3*BLOCK)-x, by = data.getFloat(i+3*BLOCK+4)-y, bz = data.getFloat(i+3*BLOCK+8)-z;
            float nx = ay*bz-az*by, ny = az*bx-ax*bz, nz = ax*by-ay*bx;
            float len = (float)Math.sqrt(nx*nx + ny*ny + nz*nz);
            if (len < 1.e-6f) { nx = nz = 0; ny = len = 1; }
            int normal = unit(nx/len, ny/len, nz/len, 0);
            float u = data.getFloat(i+16), v = data.getFloat(i+20);
            float du = data.getFloat(i+BLOCK+16)-u, dv = data.getFloat(i+BLOCK+20)-v;
            float eu = data.getFloat(i+3*BLOCK+16)-u, ev = data.getFloat(i+3*BLOCK+20)-v;
            float sign = du*ev - eu*dv < 0 ? -1 : 1;
            float tx = ax*ev - bx*dv, ty = ay*ev - by*dv, tz = az*ev - bz*dv;
            float length = (float)Math.sqrt(tx*tx+ty*ty+tz*tz);
            if (length < 1.e-10f) { tx = length = 1; ty = tz = 0; }
            int tangent = unit(tx*sign/length, ty*sign/length, tz*sign/length, sign);
            float midU = u + (du + eu + data.getFloat(i+2*BLOCK+16) - u) * .25f;
            float midV = v + (dv + ev + data.getFloat(i+2*BLOCK+20) - v) * .25f;
            int material = pack.material(midU, midV);
            boolean plant = (material & 0x20000) != 0 && Math.abs(ny) < .01f * len;
            // Crossed plants receive skylight from above on both sides of their thin leaves.
            if (plant) normal = unit(0, 1, 0, 0);
            float cx = middle(x + .5f*(ax+bx), nx/len);
            float cy = middle(y + .5f*(ay+by), ny/len);
            float cz = middle(z + .5f*(az+bz), nz/len);
            for (int j = i; j < i+4*BLOCK; j += BLOCK) {
                out.putLong(data.getLong(j)).putInt(data.getInt(j+8));
                out.putInt(normal).putInt(tangent);
                out.putShort((short)material).putShort((short)((material >>> 16) & 1));
                out.putShort((short)Math.round(midU * 65535)).putShort((short)Math.round(midV * 65535));
                out.put(offset(cx, data.getFloat(j))).put(offset(cy, data.getFloat(j+4)))
                        .put(offset(cz, data.getFloat(j+8))).put((byte)0);
                out.putInt(0).putLong(data.getLong(j+12)).putLong(data.getLong(j+20));
            }
            colors(data, i, out, old, separate, plant, nx/len, ny/len, nz/len);
        }
        out.flip();
        return out;
    }

    // Legacy vertices multiply the tint by face shade and ambient occlusion.
    // Recover the common tint of a face and its relative corner occlusion.
    // Keep the original RGBA as well, for fallback and switching shaders off.
    private static void colors(ByteBuffer data, int i, ByteBuffer out, boolean old, boolean separate,
                               boolean plant, float nx, float ny, float nz) {
        float shade = 1;
        if (!old && !plant) {
            if (ny < -.999f) shade = .5f;
            else if (Math.abs(nx) > .999f) shade = .6f;
            else if (Math.abs(nz) > .999f) shade = .8f;
        }
        int r = 0, g = 0, b = 0;
        if (separate) {
            for (int c = i + 12; c < i + BLOCK*4; c += BLOCK) {
                r = Math.max(r, data.get(c) & 255);
                g = Math.max(g, data.get(c+1) & 255);
                b = Math.max(b, data.get(c+2) & 255);
            }
        }
        int sum = r + g + b;
        float scale = 1 / shade;
        for (int j = i + 12, dst = out.position() - 4 * STRIDE + 32; j < i + BLOCK*4; j += BLOCK, dst += STRIDE) {
            int a = data.get(j+3) & 255;
            int red = data.get(j) & 255, green = data.get(j+1) & 255, blue = data.get(j+2) & 255;
            if (sum != 0 && a == 255) {
                a = Math.min(255, (255 * (red+green+blue) + sum/2) / sum);
                red = r;
                green = g;
                blue = b;
            }
            out.put(dst, (byte)Math.min(255, Math.round(red * scale)));
            out.put(dst+1, (byte)Math.min(255, Math.round(green * scale)));
            out.put(dst+2, (byte)Math.min(255, Math.round(blue * scale)));
            out.put(dst+3, (byte)a);
        }
    }

    private static float middle(float x, float n) { return (float)Math.floor(x - n * .001f) + .5f; }
    private static byte offset(float x, float value) { return (byte)Math.max(-127, Math.min(127, Math.round((x-value)*64))); }

    private static int unit(float x, float y, float z, float w) {
        int bits = Math.round(x*127)&255 | (Math.round(y*127)&255) << 8
                | (Math.round(z*127)&255) << 16 | Math.round(w*127) << 24;
        return ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? bits : Integer.reverseBytes(bits);
    }

    public static long bind(int stride) {
        Pack pack = stride == STRIDE ? Shaders.enabled() : null;
        if (pack == null || !pack.vertexData()) { end(); return stride - 16L; }
        if (!bound) {
            GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
            for (int a = 10; a <= 13; a++) GL20.glEnableVertexAttribArray(a);
            bound = true;
        }
        GL11.glNormalPointer(GL11.GL_BYTE, stride, 12L);
        GL20.glVertexAttribPointer(10, 2, GL11.GL_UNSIGNED_SHORT, false, stride, 20L);
        GL20.glVertexAttribPointer(11, 2, GL11.GL_UNSIGNED_SHORT, true, stride, 24L);
        GL20.glVertexAttribPointer(12, 4, GL11.GL_BYTE, true, stride, 16L);
        GL20.glVertexAttribPointer(13, 3, GL11.GL_BYTE, false, stride, 28L);
        return 32L;
    }

    public static void end() {
        if (!bound) return;
        GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
        for (int a = 10; a <= 13; a++) GL20.glDisableVertexAttribArray(a);
        bound = false;
    }
}
