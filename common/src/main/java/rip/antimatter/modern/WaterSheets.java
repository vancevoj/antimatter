package rip.antimatter.modern;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.pipeline.IndexType;
import rip.antimatter.api.ShaderBridge;
import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.LongAdder;

/** Merge a single level sheet of still water. Opposite faces remain separate for sorting from below.
 * A 26.3 block vertex has no table of baked corners. The high byte of each light coordinate and
 * the two floats of a repeated texture can carry both ends of the tile without a larger vertex. */
public final class WaterSheets {
    private static final int STEP = FaceOrder.STRIDE, FACE = FaceOrder.QUAD, SCALE = 1 << 20;
    static volatile boolean shader;
    private static final LongAdder before = new LongAdder(), after = new LongAdder(), joined = new LongAdder(), left = new LongAdder();

    private static final class Work {
        final int[] cells = new int[512];
        final long[] color = new long[512];
        final long[] u = new long[512], v = new long[512];
        final ByteBuffer result = ByteBuffer.allocate(512 * FACE).order(java.nio.ByteOrder.nativeOrder());
        final int[] originals = new int[512];
    }

    private static final ThreadLocal<Work> WORK = ThreadLocal.withInitial(Work::new);

    /** The first bytes of a result: the rest is not needed any more. */
    private static final class Shorter extends ByteBufferBuilder.Result {
        private final ByteBufferBuilder.Result whole;
        private final int bytes;

        Shorter(ByteBufferBuilder owner, ByteBufferBuilder.Result whole, int bytes) {
            owner.super(0, 0, 0);
            this.whole = whole;
            this.bytes = bytes;
        }

        @Override
        public ByteBuffer byteBuffer() {
            return MemoryUtil.memSlice(whole.byteBuffer(), 0, bytes);
        }

        @Override
        public int size() {
            return bytes;
        }

        @Override
        public void close() {
            whole.close();
        }
    }

    private WaterSheets() {}

    public static MeshData join(MeshData mesh, ChunkSectionLayer layer, ByteBufferBuilder owner) {
        if (layer != ChunkSectionLayer.TRANSLUCENT || !Feature.WATER_SHEETS.on() || !shader
                || ShaderBridge.packActive() || !FaceOrder.ordinary(mesh)) return mesh;
        int n = mesh.drawState().vertexCount() / 4;
        if (n < 16 || n > 512) return mesh;
        ByteBuffer data = mesh.vertexBuffer().slice().order(java.nio.ByteOrder.nativeOrder());
        if (data.isReadOnly()) return mesh;
        Work w = WORK.get();
        int count = sheet(w, data, n);
        if (count <= 0 || count > n - n / 4) {
            left.increment();
            return mesh;
        }
        int corners = count * 4;
        var draw = mesh.drawState();
        MeshData out = new MeshData(new Shorter(owner, mesh.vertexBufferSlice(), count * FACE),
                new MeshData.DrawState(draw.format(), corners, draw.primitiveTopology().indexCount(corners), draw.primitiveTopology(), IndexType.least(corners)));
        if (mesh.antimatter$materials != null) {
            if (mesh.antimatter$materials.length != n) return mesh;
            out.antimatter$materials = new long[count];
            for (int i = 0; i < count; i++) out.antimatter$materials[i] = mesh.antimatter$materials[w.originals[i]];
        }
        data.put(0, w.result, 0, count * FACE);
        before.add(n);
        after.add(count);
        joined.increment();
        return out;
    }

    /** Twenty bits for the origin and sixteen for the width. Keep the original face if either would round. */
    private static long tile(float origin, float end) {
        int first = (int) (origin * SCALE), size = (int) ((end - origin) * SCALE);
        if (first < 0 || first >= SCALE || size < 1 || size > 65536
                || first != origin * SCALE || first + size != end * SCALE) return -1;
        return ((long) (size - 1) << 20) | first;
    }

    private static int sheet(Work w, ByteBuffer b, int n) {
        Arrays.fill(w.cells, -1);
        float level = b.getFloat(4);
        for (int i = 0; i < n; i++) {
            int q = i * FACE, side = FaceOrder.side(b, q);
            if (side != 0 && side != 4) return -1;
            int x = 16, z = 16;
            for (int c = q; c < q + FACE; c += STEP) {
                x = Math.min(x, (int) b.getFloat(c));
                z = Math.min(z, (int) b.getFloat(c + 8));
            }
            if ((x | z) < 0 || x > 15 || z > 15) return -1;
            int cell = (side == 0 ? 0 : 256) + z * 16 + x;
            if (w.cells[cell] >= 0) return -1;
            w.cells[cell] = i;
            int color = b.getInt(q + 12), light = b.getInt(q + 24), seen = 0;
            boolean flat = (light & 0xff00ff00) == 0;
            float u0 = Float.NaN, v0 = Float.NaN, u1 = Float.NaN, v1 = Float.NaN;
            for (int c = q; c < q + FACE; c += STEP) {
                float dx = b.getFloat(c) - x, dz = b.getFloat(c + 8) - z;
                if (b.getFloat(c + 4) != level || (dx != 0 && dx != 1) || (dz != 0 && dz != 1)) return -1;
                seen |= 1 << ((int) dx + (int) dz * 2);
                flat &= b.getInt(c + 12) == color && b.getInt(c + 24) == light;
                float u = b.getFloat(c + 16), v = b.getFloat(c + 20);
                if (dx == 0) { if (!Float.isNaN(u0) && u0 != u) return -1; u0 = u; }
                else { if (!Float.isNaN(u1) && u1 != u) return -1; u1 = u; }
                if (dz == 0) { if (!Float.isNaN(v0) && v0 != v) return -1; v0 = v; }
                else { if (!Float.isNaN(v1) && v1 != v) return -1; v1 = v; }
            }
            if (seen != 15) return -1;
            w.u[i] = flat ? tile(u0, u1) : -1;
            w.v[i] = tile(v0, v1);
            w.color[i] = (long) light << 32 | Integer.toUnsignedLong(color);
        }

        int out = 0;
        for (int cell = 0; cell < 512; cell++) {
            int i = w.cells[cell];
            if (i < 0) continue;
            int x = cell & 15, z = cell >> 4 & 15, wide = 1, high = 1;
            if (w.u[i] >= 0 && w.v[i] >= 0) {
                while (x + wide < 16 && same(w, i, w.cells[cell + wide])) wide++;
                grow:
                while (z + high < 16) {
                    for (int t = 0; t < wide; t++) if (!same(w, i, w.cells[cell + high * 16 + t])) break grow;
                    high++;
                }
            }
            for (int j = 0; j < high; j++) Arrays.fill(w.cells, cell + j * 16, cell + j * 16 + wide, -1);
            int to = out * FACE;
            w.result.put(to, b, i * FACE, FACE);
            w.originals[out++] = i;
            if (wide == 1 && high == 1) continue;
            for (int c = to; c < to + FACE; c += STEP) {
                if (w.result.getFloat(c) != x) w.result.putFloat(c, x + wide);
                if (w.result.getFloat(c + 8) != z) w.result.putFloat(c + 8, z + high);
                encode(w.result, c + 16, c + 24, w.u[i]);
                encode(w.result, c + 20, c + 26, w.v[i]);
            }
        }
        return out;
    }

    private static boolean same(Work w, int a, int b) {
        return b >= 0 && w.color[a] == w.color[b] && w.u[a] == w.u[b] && w.v[a] == w.v[b];
    }

    /** The low thirty bits travel as a finite, negative normal float. The other six travel with the light. */
    private static void encode(ByteBuffer b, int uv, int light, long value) {
        b.putInt(uv, 0x80800000 + ((int) value & 0x3fffffff));
        b.putShort(light, (short) (b.getShort(light) | 0xc000 | (value >>> 30) << 8));
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Water sheets: %s; %d sections with %d faces for %d, %d sections are more than a sheet",
                !Feature.WATER_SHEETS.on() ? "off" : shader ? "on" : "not possible, the land's shader is not the known one", joined.sum(), after.sum(), before.sum(), left.sum());
    }
}
