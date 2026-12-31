package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.lwjgl.system.MemoryUtil;

/**
 * The faces of one section layer, put together by the side they look to (the order inside a side stays). A side whose
 * faces all look away from the camera is then left out of the draw as one run: the GPU would throw those faces away
 * itself, but only after working out their corners. A finished layer is one record per face and behind them, once each,
 * the corners of every kind of face used. Everything is read from there, whoever wrote it (Fabric API writes its own).
 */
public final class FaceOrder {
    /** Sides: down, west, north, any other direction, up, south, east, then the four diagonals of plants. */
    public static final int SIDES = 11, FREE = 3, DIAGONAL = 7;
    static final float[] NX = {0, -1, 0, 0, 0, 0, 1, -1, 1, 1, -1}, NY = {-1, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0}, NZ = {0, 0, -1, 0, 0, 1, 0, -1, -1, 1, 1};
    private static final int FACE = 32;

    /** One past the last face of each side, and the smallest distance of its faces along their normal, from the section's corner. */
    public final int[] end = new int[SIDES];
    public final float[] near = new float[SIDES];
    /** The box around the faces of each side, in eighths of a block from two blocks before the section's corner, rounded outwards: x, y, z in a byte each. 0 below and 255 above: it may reach any further on that side. */
    public final int[] low = new int[SIDES], high = new int[SIDES];
    /** Holds faces with holes whose texture moves (fire, kelp): where one sees through them changes without a new mesh. */
    public boolean moving;

    private FaceOrder() {
    }

    private static final class Work {
        byte[] side = new byte[256];
        float[] base = new float[256];
        byte[] of = new byte[4096];
        /** Of each kind of quad: its box. */
        float[] box = new float[256 * 6];
        final float[] sides = new float[SIDES * 6];
        long copy;
        int room;

        long copy(int bytes) {
            if (room < bytes) {
                if (copy != 0) MemoryUtil.nmemFree(copy);
                room = Math.max(bytes, 1 << 18);
                copy = MemoryUtil.nmemAllocChecked(room);
            }
            return copy;
        }
    }

    private static final ThreadLocal<Work> WORK = ThreadLocal.withInitial(Work::new);

    /** How many kinds of faces stand behind the records of a layer, or -1: not written the way we know. */
    static int kinds(MeshData mesh, ChunkSectionLayer layer) {
        long rest = mesh.vertexBuffer().remaining() - (long) (mesh.drawState().vertexCount() / 4) * FACE;
        int one = layer.vertexBufferBakedFaceSize();
        return layer.vertexBufferFaceSize() != FACE || one < 48 || rest <= 0 || rest % one != 0 ? -1 : (int) (rest / one);
    }

    /** Which side a kind of face looks to, by its own corners: both of its triangles must agree. */
    static int side(long q, int corner) {
        int s = side(q, q + corner, q + corner * 2L);
        return s != FREE && s == side(q + corner * 2L, q + corner * 3L, q) ? s : FREE;
    }

    private static int side(long a, long b, long c) {
        float ax0 = MemoryUtil.memGetFloat(a), ay0 = MemoryUtil.memGetFloat(a + 4), az0 = MemoryUtil.memGetFloat(a + 8);
        float ux = MemoryUtil.memGetFloat(b) - ax0, uy = MemoryUtil.memGetFloat(b + 4) - ay0, uz = MemoryUtil.memGetFloat(b + 8) - az0;
        float vx = MemoryUtil.memGetFloat(c) - ax0, vy = MemoryUtil.memGetFloat(c + 4) - ay0, vz = MemoryUtil.memGetFloat(c + 8) - az0;
        float x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx, l = (float) Math.sqrt(x * x + y * y + z * z);
        if (!(l > 1e-6F)) return FREE;
        x /= l;
        y /= l;
        z /= l;
        float ax = Math.abs(x), ay = Math.abs(y), az = Math.abs(z);
        if (ay > 0.99999F) return y < 0 ? 0 : 4;
        if (ax > 0.99999F) return x < 0 ? 1 : 6;
        if (az > 0.99999F) return z < 0 ? 2 : 5;
        if (ay < 1e-4F && Math.abs(ax - az) < 1e-4F) return z < 0 ? (x < 0 ? 7 : 8) : (x > 0 ? 9 : 10);
        return FREE;
    }

    /** The box around every kind of face, from the corners behind the records. */
    private static void boxes(Work w, long table, int kinds, int corner) {
        if (w.box.length < kinds * 6) w.box = new float[kinds * 12];
        float[] box = w.box;
        for (int i = 0; i < kinds; i++) {
            long q = table + (long) i * corner * 4;
            int at = i * 6;
            for (int c = 0; c < 3; c++) {
                float a = MemoryUtil.memGetFloat(q + c * 4L), b = MemoryUtil.memGetFloat(q + corner + c * 4L), d = MemoryUtil.memGetFloat(q + corner * 2L + c * 4L), e = MemoryUtil.memGetFloat(q + corner * 3L + c * 4L);
                box[at + c] = Math.min(Math.min(a, b), Math.min(d, e));
                box[at + 3 + c] = Math.max(Math.max(a, b), Math.max(d, e));
            }
        }
    }

    /** Whether one of the kinds of faces shows a moving texture. */
    private static boolean moving(long table, int kinds, int corner) {
        MovingTextures all = MovingTextures.now;
        if (all == null) return true;
        for (int i = 0; i < kinds; i++) {
            long q = table + (long) i * corner * 4;
            float u = 0, v = 0;
            for (int c = 0; c < 4; c++, q += corner) {
                u += MemoryUtil.memGetFloat(q + 12);
                v += MemoryUtil.memGetFloat(q + 16);
            }
            if (all.at(u / 4, v / 4)) return true;
        }
        return false;
    }

    // ---- for a builder that knows its faces already (package mesher)

    /** Works out what is needed of one kind of face, corners 32 bytes apart: its distance along its side's normal, its box (6 floats), its side. */
    public static void describe(long quad, long near, long box, long side) {
        int s = side(quad, 32);
        float n = Float.MAX_VALUE;
        for (int v = 0; v < 4; v++) {
            long q = quad + v * 32L;
            n = Math.min(n, NX[s] * MemoryUtil.memGetFloat(q) + NY[s] * MemoryUtil.memGetFloat(q + 4) + NZ[s] * MemoryUtil.memGetFloat(q + 8));
        }
        MemoryUtil.memPutFloat(near, n);
        for (int k = 0; k < 3; k++) {
            float a = MemoryUtil.memGetFloat(quad + k * 4L), b = MemoryUtil.memGetFloat(quad + 32 + k * 4L), c = MemoryUtil.memGetFloat(quad + 64 + k * 4L), d = MemoryUtil.memGetFloat(quad + 96 + k * 4L);
            MemoryUtil.memPutFloat(box + k * 4L, Math.min(Math.min(a, b), Math.min(c, d)));
            MemoryUtil.memPutFloat(box + 12 + k * 4L, Math.max(Math.max(a, b), Math.max(c, d)));
        }
        MemoryUtil.memPutInt(side, s);
    }

    /** How far a place in the section lies along a side's normal. */
    public static float along(int s, int place) {
        return (NX[s] * ((place & 255) - 7) + NY[s] * ((place >> 8 & 255) - 7) + NZ[s] * ((place >> 16 & 255) - 7)) / 15.0F;
    }

    /** {@link #grow(float[], int, float[], int, int)} with the box of the kind in memory. */
    public static void grow(float[] boxes, int s, long kind, int place) {
        for (int k = 0; k < 3; k++) {
            float at = ((place >> 8 * k & 255) - 7) / 15.0F;
            boxes[s + k] = Math.min(boxes[s + k], MemoryUtil.memGetFloat(kind + k * 4L) + at);
            boxes[s + 3 + k] = Math.max(boxes[s + 3 + k], MemoryUtil.memGetFloat(kind + 12 + k * 4L) + at);
        }
    }

    /** Whether one of the kinds shows a moving texture (see {@link #moving}). */
    public static boolean movingKind(long quad) {
        return moving(quad, 1, 32);
    }

    /** From finished numbers; without ends: one box around a translucent layer. */
    public static FaceOrder made(int[] ends, float[] near, float[] boxes) {
        FaceOrder o = new FaceOrder();
        if (ends == null) {
            o.low[0] = low(boxes, 0);
            o.high[0] = high(boxes, 0);
            return o;
        }
        System.arraycopy(ends, 0, o.end, 0, SIDES);
        System.arraycopy(near, 0, o.near, 0, SIDES);
        for (int s = 0; s < SIDES; s++) {
            o.low[s] = low(boxes, s * 6);
            o.high[s] = high(boxes, s * 6);
        }
        return o;
    }

    private static void clear(float[] boxes) {
        for (int i = 0; i < boxes.length; i++) boxes[i] = i % 6 < 3 ? Float.MAX_VALUE : -Float.MAX_VALUE;
    }

    /** Puts one face into a box: the box of its kind at the face's place. */
    private static void grow(float[] boxes, int s, float[] kinds, int k, int place) {
        float x = ((place & 255) - 7) / 15.0F, y = ((place >> 8 & 255) - 7) / 15.0F, z = ((place >> 16 & 255) - 7) / 15.0F;
        boxes[s] = Math.min(boxes[s], kinds[k] + x);
        boxes[s + 1] = Math.min(boxes[s + 1], kinds[k + 1] + y);
        boxes[s + 2] = Math.min(boxes[s + 2], kinds[k + 2] + z);
        boxes[s + 3] = Math.max(boxes[s + 3], kinds[k + 3] + x);
        boxes[s + 4] = Math.max(boxes[s + 4], kinds[k + 4] + y);
        boxes[s + 5] = Math.max(boxes[s + 5], kinds[k + 5] + z);
    }

    private static int low(float[] b, int at) {
        int x = (int) Math.floor((b[at] + 2) * 8), y = (int) Math.floor((b[at + 1] + 2) * 8), z = (int) Math.floor((b[at + 2] + 2) * 8);
        return Math.clamp(x, 0, 255) | Math.clamp(y, 0, 255) << 8 | Math.clamp(z, 0, 255) << 16;
    }

    private static int high(float[] b, int at) {
        int x = (int) Math.ceil((b[at + 3] + 2) * 8), y = (int) Math.ceil((b[at + 4] + 2) * 8), z = (int) Math.ceil((b[at + 5] + 2) * 8);
        return Math.clamp(x, 0, 255) | Math.clamp(y, 0, 255) << 8 | Math.clamp(z, 0, 255) << 16;
    }

    /** Called with a finished mesh, before it is sent anywhere. Water and glass keep their order: they are sorted by distance. */
    public static void sort(MeshData mesh, ChunkSectionLayer layer) {
        int faces = mesh.drawState().vertexCount() / 4, kinds = kinds(mesh, layer), corner = layer.vertexBufferBakedFaceSize() / 4;
        if (kinds < 0) return;
        long at = MemoryUtil.memAddress(mesh.vertexBuffer()), table = at + (long) faces * FACE;
        if (layer == ChunkSectionLayer.TRANSLUCENT) {
            FaceOrder all = around(at, faces, table, kinds, corner);
            if (all != null) mesh.antimatter$faces = all;
            return;
        }
        Work w = WORK.get();
        if (w.side.length < kinds) {
            w.side = new byte[kinds * 2];
            w.base = new float[kinds * 2];
        }
        boxes(w, table, kinds, corner);
        if (w.of.length < faces) w.of = new byte[faces * 2];
        for (int i = 0; i < kinds; i++) {
            long q = table + (long) i * corner * 4;
            int s = side(q, corner);
            w.side[i] = (byte) s;
            float near = Float.MAX_VALUE;
            for (int v = 0; v < 4; v++, q += corner) near = Math.min(near, NX[s] * MemoryUtil.memGetFloat(q) + NY[s] * MemoryUtil.memGetFloat(q + 4) + NZ[s] * MemoryUtil.memGetFloat(q + 8));
            w.base[i] = near;
        }
        FaceOrder o = new FaceOrder();
        java.util.Arrays.fill(o.near, Float.MAX_VALUE);
        float[] boxes = w.sides;
        clear(boxes);
        int[] count = o.end;
        for (int i = 0; i < faces; i++) {
            long f = at + (long) i * FACE;
            int kind = MemoryUtil.memGetInt(f + 20);
            if (kind < 0 || kind >= kinds) return; // not a place in the list behind the records
            int s = w.side[kind], p = MemoryUtil.memGetInt(f);
            w.of[i] = (byte) s;
            count[s]++;
            float near = w.base[kind] + (NX[s] * ((p & 255) - 7) + NY[s] * ((p >> 8 & 255) - 7) + NZ[s] * ((p >> 16 & 255) - 7)) / 15.0F;
            if (near < o.near[s]) o.near[s] = near;
            grow(boxes, s * 6, w.box, kind * 6, p);
        }
        int[] next = new int[SIDES];
        int sum = 0, used = 0;
        for (int s = 0; s < SIDES; s++) {
            next[s] = sum;
            if (count[s] != 0) used++;
            sum += count[s];
            count[s] = sum;
        }
        if (used > 1) {
            long copy = w.copy(faces * FACE);
            MemoryUtil.memCopy(at, copy, (long) faces * FACE);
            for (int i = 0; i < faces; i++) {
                long from = copy + (long) i * FACE, to = at + (long) next[w.of[i]]++ * FACE;
                MemoryUtil.memPutLong(to, MemoryUtil.memGetLong(from));
                MemoryUtil.memPutLong(to + 8, MemoryUtil.memGetLong(from + 8));
                MemoryUtil.memPutLong(to + 16, MemoryUtil.memGetLong(from + 16));
                MemoryUtil.memPutLong(to + 24, MemoryUtil.memGetLong(from + 24));
            }
        }
        for (int s = 0; s < SIDES; s++) {
            o.low[s] = low(boxes, s * 6);
            o.high[s] = high(boxes, s * 6);
        }
        o.moving = layer == ChunkSectionLayer.CUTOUT && moving(table, kinds, corner);
        mesh.antimatter$faces = o;
    }

    /** Water and glass: only the box around all faces. */
    private static FaceOrder around(long at, int faces, long table, int kinds, int corner) {
        Work w = WORK.get();
        boxes(w, table, kinds, corner);
        clear(w.sides);
        for (int i = 0; i < faces; i++) {
            long f = at + (long) i * FACE;
            int kind = MemoryUtil.memGetInt(f + 20);
            if (kind < 0 || kind >= kinds) return null;
            grow(w.sides, 0, w.box, kind * 6, MemoryUtil.memGetInt(f));
        }
        FaceOrder o = new FaceOrder();
        o.low[0] = low(w.sides, 0);
        o.high[0] = high(w.sides, 0);
        return o;
    }
}
