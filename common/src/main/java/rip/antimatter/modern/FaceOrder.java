package rip.antimatter.modern;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

/** On 26.3 a block face consists of four ordinary vertices, including their final colours.
 * Only group planar faces whose two triangles have the same axis-aligned normal. */
public final class FaceOrder {
    static final int SIDES = 7, FREE = 3;
    static final float[] NX = {0, -1, 0, 0, 0, 0, 1};
    static final float[] NY = {-1, 0, 0, 0, 1, 0, 0};
    static final float[] NZ = {0, 0, -1, 0, 0, 1, 0};
    static final int STRIDE = 28, QUAD = STRIDE * 4;
    final int[] end = new int[SIDES];
    final float[] near = new float[SIDES];
    final int[] low = new int[SIDES], high = new int[SIDES];
    boolean moving;

    private static final class Work {
        byte[] side = new byte[4096];
        byte[] sorted = new byte[4096 * QUAD];
        final int[] next = new int[SIDES];
        final float[] bounds = new float[SIDES * 6];
    }

    private static final ThreadLocal<Work> LOCAL = ThreadLocal.withInitial(Work::new);

    private FaceOrder() {}

    static int side(float x, float y, float z) {
        if (x == 0 && z == 0) return y < 0 ? 0 : y > 0 ? 4 : FREE;
        if (y == 0 && z == 0) return x < 0 ? 1 : x > 0 ? 6 : FREE;
        if (x == 0 && y == 0) return z < 0 ? 2 : z > 0 ? 5 : FREE;
        return FREE;
    }

    private static int side(ByteBuffer b, int a, int p, int q) {
        float x = b.getFloat(a), y = b.getFloat(a + 4), z = b.getFloat(a + 8);
        float ux = b.getFloat(p) - x, uy = b.getFloat(p + 4) - y, uz = b.getFloat(p + 8) - z;
        float vx = b.getFloat(q) - x, vy = b.getFloat(q + 4) - y, vz = b.getFloat(q + 8) - z;
        return side(uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx);
    }

    static int side(ByteBuffer b, int at) {
        int third = at + STRIDE * 2;
        int s = side(b, at, at + STRIDE, third);
        return s == FREE || s != side(b, third, third + STRIDE, at) ? FREE : s;
    }

    private static int packed(float[] box, int at, boolean upper) {
        int word = 0;
        for (int axis = 0; axis < 3; axis++) {
            float x = (box[at + axis] + 2) * 8;
            word |= Math.clamp((int) (upper ? Math.ceil(x) : Math.floor(x)), 0, 255) << axis * 8;
        }
        return word;
    }

    static boolean ordinary(MeshData mesh) {
        var draw = mesh.drawState();
        return draw.format() == DefaultVertexFormat.BLOCK && draw.format().getVertexSize() == STRIDE
                && draw.primitiveTopology() == PrimitiveTopology.QUADS && draw.vertexCount() % 4 == 0
                && draw.indexCount() == draw.vertexCount() / 4 * 6 && mesh.indexBuffer() == null
                && mesh.vertexBuffer().remaining() == (long) draw.vertexCount() * STRIDE;
    }

    public static void sort(MeshData mesh, ChunkSectionLayer layer) {
        if (!ordinary(mesh) || !layer.pipeline(false).isCull() || !layer.pipeline(true).isCull()) return;
        ByteBuffer b = mesh.vertexBuffer().slice().order(ByteOrder.nativeOrder());
        int n = b.remaining() / QUAD;
        if (n == 0) return;
        Work work = LOCAL.get();
        if (work.side.length < n) work.side = new byte[n];
        float[] box = work.bounds;
        for (int i = 0; i < box.length; i++) box[i] = i % 6 < 3 ? Float.POSITIVE_INFINITY : Float.NEGATIVE_INFINITY;
        FaceOrder order = new FaceOrder();
        Arrays.fill(order.near, Float.POSITIVE_INFINITY);
        boolean water = layer == ChunkSectionLayer.TRANSLUCENT;
        for (int i = 0; i < n; i++) {
            int at = i * QUAD, s = water ? 0 : side(b, at);
            work.side[i] = (byte) s;
            order.end[s]++;
            int k = s * 6;
            for (int v = at; v < at + QUAD; v += STRIDE) {
                float x = b.getFloat(v), y = b.getFloat(v + 4), z = b.getFloat(v + 8);
                if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) return;
                box[k] = Math.min(x, box[k]);
                box[k + 1] = Math.min(y, box[k + 1]);
                box[k + 2] = Math.min(z, box[k + 2]);
                box[k + 3] = Math.max(x, box[k + 3]);
                box[k + 4] = Math.max(y, box[k + 4]);
                box[k + 5] = Math.max(z, box[k + 5]);
                order.near[s] = Math.min(order.near[s], x * NX[s] + y * NY[s] + z * NZ[s]);
            }
        }
        int used = 0, next = 0;
        for (int s = 0; s < SIDES; s++) {
            work.next[s] = next;
            if (order.end[s] > 0) {
                order.low[s] = packed(box, s * 6, false);
                order.high[s] = packed(box, s * 6 + 3, true);
                used++;
            }
            order.end[s] = next += order.end[s];
        }
        // Keep water and glass in the order used for translucent sorting.
        if (used > 1 && !water) {
            if (b.isReadOnly()) return;
            if (work.sorted.length < b.remaining()) work.sorted = new byte[b.remaining()];
            long[] materials = mesh.antimatter$materials;
            long[] reordered = materials != null && materials.length == n ? new long[n] : null;
            for (int i = 0; i < n; i++) {
                int to = work.next[work.side[i]]++;
                b.get(i * QUAD, work.sorted, to * QUAD, QUAD);
                if (reordered != null) reordered[to] = materials[i];
            }
            mesh.antimatter$materials = reordered;
            b.put(0, work.sorted, 0, n * QUAD);
        }
        order.moving = layer == ChunkSectionLayer.CUTOUT;
        mesh.antimatter$faces = order;
    }
}
