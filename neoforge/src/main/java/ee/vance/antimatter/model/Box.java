package ee.vance.antimatter.model;

import org.joml.Math;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

/**
 * A cube that is an ordinary box: two values per axis, four corners per face, normals along the axes. Its eight corners
 * share most of their arithmetic (2, 4 and 8 steps per output value instead of 24), its faces share the six normals of
 * their part, and a vertex goes out in five writes instead of nine. The operations are JOML's own, in its order, so
 * every value is the same to the last bit. Anything else is written by {@link FastModel} corner by corner.
 */
public final class Box {
    final float x0, x1, y0, y1, z0, z1;
    final int faces;
    /** Per face the side it faces: +x -x +y -y +z -z; per vertex its corner (bits x, y, z) and texture place (u low, v high). */
    private final int[] side, corner;
    /** Per face the way it faces by the order of its corners (1, -1 along its axis; 0: no surface) and where it lies on that axis. */
    private final float[] front, where;
    private final long[] uv;
    private final float[] uvs;

    private Box(float[] v, int[] side, int[] corner, float[] uvs) {
        x0 = v[0];
        x1 = v[1];
        y0 = v[2];
        y1 = v[3];
        z0 = v[4];
        z1 = v[5];
        this.faces = side.length;
        this.side = side;
        this.corner = corner;
        this.uvs = uvs;
        this.uv = new long[uvs.length / 2];
        for (int i = 0; i < uv.length; i++) uv[i] = pair(uvs[i * 2], uvs[i * 2 + 1]);
        front = new float[faces];
        where = new float[faces];
        for (int q = 0; q < faces; q++) {
            Vector3f a = point(v, corner[q * 4]), b = point(v, corner[q * 4 + 1]), c = point(v, corner[q * 4 + 2]), d = point(v, corner[q * 4 + 3]);
            int axis = side[q] >> 1;
            float at = a.get(axis);
            if (b.get(axis) != at || c.get(axis) != at || d.get(axis) != at) continue;
            float one = b.sub(a, new Vector3f()).cross(c.sub(a, new Vector3f())).get(axis), two = c.sub(a, new Vector3f()).cross(d.sub(a, new Vector3f())).get(axis);
            if (!(one * two > 0)) continue;
            front[q] = one > 0 ? 1 : -1;
            where[q] = at;
        }
    }

    private static Vector3f point(float[] v, int corner) {
        return new Vector3f(v[corner & 1], v[2 + (corner >> 1 & 1)], v[4 + (corner >> 2)]);
    }

    /** The faces that do not look away from the eye, one bit each. */
    int seen(Eye e) {
        int bits = 0;
        for (int q = 0; q < faces; q++) {
            int axis = side[q] >> 1;
            float at = axis == 0 ? e.x : axis == 1 ? e.y : e.z;
            if (front[q] == 0 || !(front[q] * (at - e.scale * where[q]) < e.far)) bits |= 1 << q;
        }
        return bits;
    }

    /** Null when the cube is not an ordinary box. */
    static Box of(int polys, float[] pos, float[] normal, int[] start, int[] corner, float[] uv) {
        if (polys == 0 || polys > 30) return null;
        float[] v = new float[6];
        int[] many = new int[3], side = new int[polys], at = new int[polys * 4];
        for (int q = 0; q < polys; q++) {
            if (start[q + 1] != q * 4 + 4) return null;
            side[q] = side(normal[q * 3], normal[q * 3 + 1], normal[q * 3 + 2]);
            if (side[q] < 0) return null;
        }
        for (int k = 0; k < at.length; k++) {
            for (int a = 0; a < 3; a++) {
                float f = pos[corner[k] * 3 + a];
                int i = 0;
                while (i < many[a] && Float.floatToRawIntBits(v[a * 2 + i]) != Float.floatToRawIntBits(f)) i++;
                if (i == 2) return null;
                if (i == many[a]) {
                    v[a * 2 + i] = f;
                    many[a]++;
                }
                at[k] |= i << a;
            }
        }
        return new Box(v, side, at, uv);
    }

    private static int side(float x, float y, float z) {
        if (y == 0 && z == 0) return x == 1 ? 0 : x == -1 ? 1 : -1;
        if (x == 0 && z == 0) return y == 1 ? 2 : y == -1 ? 3 : -1;
        if (x == 0 && y == 0) return z == 1 ? 4 : z == -1 ? 5 : -1;
        return -1;
    }

    static long pair(float low, float high) {
        return Float.floatToRawIntBits(low) & 0xFFFFFFFFL | (long) Float.floatToRawIntBits(high) << 32;
    }

    /** The six normals of a part, packed as the vertex holds them: the columns of its normal matrix and their opposites. */
    public static void normals(Matrix3f n, boolean trusted, Vector3f tmp, int[] out) {
        if (!((n.m00 + n.m01 + n.m02 + n.m10 + n.m11 + n.m12 + n.m20 + n.m21 + n.m22) * 0.0F == 0.0F)) { // a part squashed flat: 1 / 0 is in here, and the game's sum with 0 times that is no number
            for (int i = 0; i < 6; i++) {
                float s = (i & 1) == 0 ? 1.0F : -1.0F;
                n.transform(i >> 1 == 0 ? s : 0.0F, i >> 1 == 1 ? s : 0.0F, i >> 1 == 2 ? s : 0.0F, tmp);
                if (!trusted) tmp.normalize();
                out[i] = FastModel.normalByte(tmp.x) | FastModel.normalByte(tmp.y) << 8 | FastModel.normalByte(tmp.z) << 16;
            }
            return;
        }
        column(tmp.set(n.m00, n.m01, n.m02), trusted, out, 0);
        column(tmp.set(n.m10, n.m11, n.m12), trusted, out, 2);
        column(tmp.set(n.m20, n.m21, n.m22), trusted, out, 4);
    }

    private static void column(Vector3f v, boolean trusted, int[] out, int at) {
        if (!trusted) v.normalize();
        out[at] = FastModel.normalByte(v.x) | FastModel.normalByte(v.y) << 8 | FastModel.normalByte(v.z) << 16;
        out[at + 1] = FastModel.normalByte(-v.x) | FastModel.normalByte(-v.y) << 8 | FastModel.normalByte(-v.z) << 16;
    }

    /** The eight corners: x and y in one number, z and the colour in the next. */
    private void corners(Matrix4f m, int abgr, long[] at, Vector3f tmp) {
        long color = (long) abgr << 32;
        if ((m.properties() & (Matrix4fc.PROPERTY_IDENTITY | Matrix4fc.PROPERTY_TRANSLATION)) != 0) { // JOML goes a shorter way then
            for (int c = 0; c < 8; c++) {
                m.transformPosition((c & 1) == 0 ? x0 : x1, (c & 2) == 0 ? y0 : y1, (c & 4) == 0 ? z0 : z1, tmp);
                at[c * 2] = pair(tmp.x, tmp.y);
                at[c * 2 + 1] = Float.floatToRawIntBits(tmp.z) & 0xFFFFFFFFL | color;
            }
            return;
        }
        float x0 = this.x0, x1 = this.x1, y0 = this.y0, y1 = this.y1, z0 = this.z0, z1 = this.z1;
        float a = m.m00(), b = m.m10(), c = m.m20(), d = m.m30(), p = Math.fma(c, z0, d), q = Math.fma(c, z1, d);
        float p0 = Math.fma(b, y0, p), p1 = Math.fma(b, y1, p), q0 = Math.fma(b, y0, q), q1 = Math.fma(b, y1, q);
        float r0 = Math.fma(a, x0, p0), r1 = Math.fma(a, x1, p0), r2 = Math.fma(a, x0, p1), r3 = Math.fma(a, x1, p1);
        float r4 = Math.fma(a, x0, q0), r5 = Math.fma(a, x1, q0), r6 = Math.fma(a, x0, q1), r7 = Math.fma(a, x1, q1);
        a = m.m01();
        b = m.m11();
        c = m.m21();
        d = m.m31();
        p = Math.fma(c, z0, d);
        q = Math.fma(c, z1, d);
        p0 = Math.fma(b, y0, p);
        p1 = Math.fma(b, y1, p);
        q0 = Math.fma(b, y0, q);
        q1 = Math.fma(b, y1, q);
        at[0] = pair(r0, Math.fma(a, x0, p0));
        at[2] = pair(r1, Math.fma(a, x1, p0));
        at[4] = pair(r2, Math.fma(a, x0, p1));
        at[6] = pair(r3, Math.fma(a, x1, p1));
        at[8] = pair(r4, Math.fma(a, x0, q0));
        at[10] = pair(r5, Math.fma(a, x1, q0));
        at[12] = pair(r6, Math.fma(a, x0, q1));
        at[14] = pair(r7, Math.fma(a, x1, q1));
        a = m.m02();
        b = m.m12();
        c = m.m22();
        d = m.m32();
        p = Math.fma(c, z0, d);
        q = Math.fma(c, z1, d);
        p0 = Math.fma(b, y0, p);
        p1 = Math.fma(b, y1, p);
        q0 = Math.fma(b, y0, q);
        q1 = Math.fma(b, y1, q);
        at[1] = Float.floatToRawIntBits(Math.fma(a, x0, p0)) & 0xFFFFFFFFL | color;
        at[3] = Float.floatToRawIntBits(Math.fma(a, x1, p0)) & 0xFFFFFFFFL | color;
        at[5] = Float.floatToRawIntBits(Math.fma(a, x0, p1)) & 0xFFFFFFFFL | color;
        at[7] = Float.floatToRawIntBits(Math.fma(a, x1, p1)) & 0xFFFFFFFFL | color;
        at[9] = Float.floatToRawIntBits(Math.fma(a, x0, q0)) & 0xFFFFFFFFL | color;
        at[11] = Float.floatToRawIntBits(Math.fma(a, x1, q0)) & 0xFFFFFFFFL | color;
        at[13] = Float.floatToRawIntBits(Math.fma(a, x0, q1)) & 0xFFFFFFFFL | color;
        at[15] = Float.floatToRawIntBits(Math.fma(a, x1, q1)) & 0xFFFFFFFFL | color;
    }

    /** The vertices in the entity layout (36 bytes, little endian). Returns where the next one goes. */
    long write(long p, int seen, Matrix4f m, int[] normals, int abgr, long overlayAndLight, Sprites sprite, long[] at, Vector3f tmp) {
        corners(m, abgr, at, tmp);
        int[] corner = this.corner;
        for (int q = 0, k = 0; q < faces; q++) {
            if ((seen >> q & 1) == 0) {
                k += 4;
                continue;
            }
            int normal = normals[side[q]];
            for (int e = k + 4; k < e; k++, p += FastModel.STRIDE) {
                int c = corner[k] * 2;
                MemoryUtil.memPutLong(p, at[c]);
                MemoryUtil.memPutLong(p + 8, at[c + 1]);
                MemoryUtil.memPutLong(p + 16, sprite == null ? uv[k] : pair(sprite.u(uvs[k * 2]), sprite.v(uvs[k * 2 + 1])));
                MemoryUtil.memPutLong(p + 24, overlayAndLight);
                MemoryUtil.memPutInt(p + 32, normal);
            }
        }
        return p;
    }
}
