package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.pipeline.IndexType;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.LongAdder;

/**
 * The still surface of a lake or an ocean is one flat sheet, but the game draws two faces for every block of it, 512 in a
 * section. Faces next to each other that look the same (colour, light, texture) become one large face here. The texture
 * goes on repeating from block to block: the land's shader is told how large one repetition is (Shaders.core). Only
 * sections whose blended layer is nothing but such a sheet are touched, so the order of blended faces cannot matter.
 */
public final class WaterSheets {
    private static final int FACE = 32, CORNER = 32, MOST_KINDS = 32;
    /** In the last number of a corner: this is a joined face. The lower bits count repetitions up to this corner. */
    static final int MARK = 0x5A7E;
    /** The land's shader is the known one and understands joined faces. */
    static volatile boolean shader;
    /** The blended layer's programs were made with that part of the shader: the setting was on when the game started. */
    public static volatile boolean asked;

    private static final LongAdder before = new LongAdder(), after = new LongAdder(), joined = new LongAdder(), left = new LongAdder();
    private static final ThreadLocal<Work> WORK = ThreadLocal.withInitial(Work::new);

    private static final class Work {
        final int[] face = new int[MOST_KINDS * 256];
        final float[] kind = new float[MOST_KINDS * 5];
        int[] rect = new int[4 * 512];
        int[] made = new int[256];
        long copy = MemoryUtil.nmemAllocChecked(1 << 16);
        int room = 1 << 16;
    }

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

    private WaterSheets() {
    }

    /** The finished blended layer of a section with its sheet joined, or as it was. Any builder thread. */
    public static MeshData join(MeshData mesh, ChunkSectionLayer layer, ByteBufferBuilder owner) {
        // Shader packs draw the land with programs of their own, which know nothing of joined faces.
        if (layer != ChunkSectionLayer.TRANSLUCENT || !asked || !shader || ShaderBridge.packActive()) return mesh;
        int faces = mesh.drawState().vertexCount() / 4, kinds = FaceOrder.kinds(mesh, layer);
        if (kinds <= 0 || layer.vertexBufferBakedFaceSize() != CORNER * 4) return mesh;
        long at = MemoryUtil.memAddress(mesh.vertexBuffer()), table = at + (long) faces * FACE;
        // The game leaves these bytes as they come from memory (an older joined face may have stood there); the shader reads them.
        for (int i = 0; i < kinds * 4; i++) MemoryUtil.memPutInt(table + (long) i * CORNER + 28, 0);
        if (!Feature.WATER_SHEETS.on() || kinds > MOST_KINDS || faces < 16 || faces > kinds * 256) return mesh;
        Work w = WORK.get();
        int rects = sheet(w, at, faces, table, kinds);
        if (rects < 0 || rects > faces - faces / 4) {
            left.increment();
            return mesh;
        }
        int bytes = write(w, at, table, rects, faces * FACE + kinds * CORNER * 4);
        if (bytes < 0) return mesh;
        before.add(faces);
        after.add(rects);
        joined.increment();
        int corners = rects * 4;
        MeshData shorter = new MeshData(new Shorter(owner, mesh.vertexBufferSlice(), bytes),
                new MeshData.DrawState(corners, mesh.drawState().primitiveTopology().indexCount(corners), mesh.drawState().primitiveTopology(), IndexType.least(corners)));
        shorter.antimatter$faces = mesh.antimatter$faces;
        return shorter;
    }

    /** Finds the rectangles: first face, width, height and kind of each. Below zero: the layer is more than one flat sheet. */
    private static int sheet(Work w, long at, int faces, long table, int kinds) {
        float level = Float.NaN;
        for (int k = 0; k < kinds; k++) {
            if (!square(table + (long) k * CORNER * 4, w.kind, k * 5)) return -1;
        }
        Arrays.fill(w.face, 0, kinds * 256, -1);
        for (int i = 0; i < faces; i++) {
            long f = at + (long) i * FACE;
            int place = MemoryUtil.memGetInt(f), k = MemoryUtil.memGetInt(f + 20);
            int x = (place & 255) - 7, y = (place >> 8 & 255) - 7, z = (place >> 16 & 255) - 7;
            if (k < 0 || k >= kinds || x < 0 || z < 0 || x % 15 != 0 || z % 15 != 0 || x > 225 || z > 225) return -1;
            float here = y / 15.0F + w.kind[k * 5];
            if (i == 0) level = here;
            else if (here != level) return -1;
            int cell = k << 8 | z / 15 << 4 | x / 15;
            if (w.face[cell] >= 0) return -1;
            w.face[cell] = i;
        }
        int n = 0;
        for (int k = 0; k < kinds; k++) {
            int base = k << 8;
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int first = w.face[base | z << 4 | x];
                    if (first < 0) continue;
                    long f = at + (long) first * FACE, look = look(f), light = MemoryUtil.memGetLong(f + 12);
                    int bright = (int) (look >>> 24), wide = 1, high = 1;
                    // One light and one brightness at all four corners: then it does not matter where the corners are.
                    if (bright == Integer.rotateLeft(bright, 8) && light == Long.rotateLeft(light, 16)) {
                        while (x + wide < 16 && same(at, w.face[base | z << 4 | x + wide], look, light)) wide++;
                        grow:
                        while (z + high < 16) {
                            for (int i = 0; i < wide; i++) if (!same(at, w.face[base | z + high << 4 | x + i], look, light)) break grow;
                            high++;
                        }
                    }
                    for (int j = 0; j < high; j++) Arrays.fill(w.face, base | z + j << 4 | x, (base | z + j << 4 | x) + wide, -1);
                    if (n * 4 == w.rect.length) w.rect = Arrays.copyOf(w.rect, n * 8);
                    int r = n++ * 4;
                    w.rect[r] = first;
                    w.rect[r + 1] = wide;
                    w.rect[r + 2] = high;
                    w.rect[r + 3] = k;
                }
            }
        }
        return n;
    }

    /** Colour and brightness. The game never writes the byte before them. */
    private static long look(long f) {
        return MemoryUtil.memGetLong(f + 4) >>> 8;
    }

    private static boolean same(long at, int face, long look, long light) {
        return face >= 0 && look(at + (long) face * FACE) == look && MemoryUtil.memGetLong(at + (long) face * FACE + 12) == light;
    }

    /** Whether a kind of face is one whole block, level, with the texture straight on it: height, then the texture's near and far edge. */
    private static boolean square(long q, float[] out, int o) {
        float y = MemoryUtil.memGetFloat(q + 4);
        int seen = 0;
        out[o] = y;
        for (int c = 0; c < 4; c++) {
            long p = q + (long) c * CORNER;
            float x = MemoryUtil.memGetFloat(p), z = MemoryUtil.memGetFloat(p + 8), u = MemoryUtil.memGetFloat(p + 12), v = MemoryUtil.memGetFloat(p + 16);
            if (x != 0 && x != 1 || z != 0 && z != 1 || MemoryUtil.memGetFloat(p + 4) != y) return false;
            int a = x == 0 ? 0 : 1, b = z == 0 ? 0 : 1;
            if ((seen & 1 << a) != 0 && out[o + 1 + a] != u || (seen & 4 << b) != 0 && out[o + 3 + b] != v || (seen & 16 << (a | b << 1)) != 0) return false;
            out[o + 1 + a] = u;
            out[o + 3 + b] = v;
            seen |= 1 << a | 4 << b | 16 << (a | b << 1);
        }
        return seen == 255;
    }

    /** Writes the rectangles over the old faces and their kinds behind them. The size of all, or below zero when it would not get smaller. */
    private static int write(Work w, long at, long table, int rects, int had) {
        int[] rect = w.rect, made = w.made;
        int kinds = 0;
        if (rects * (FACE + CORNER * 4) > w.room) {
            MemoryUtil.nmemFree(w.copy);
            w.room = rects * (FACE + CORNER * 4) * 2;
            w.copy = MemoryUtil.nmemAllocChecked(w.room);
        }
        long shapes = w.copy + (long) rects * FACE;
        for (int r = 0; r < rects; r++) {
            int wide = rect[r * 4 + 1], high = rect[r * 4 + 2], k = rect[r * 4 + 3], key = k << 10 | wide - 1 << 5 | high - 1, kind = 0;
            while (kind < kinds && made[kind] != key) kind++;
            if (kind == kinds) {
                if (kinds == made.length) made = w.made = Arrays.copyOf(made, kinds * 2);
                made[kinds++] = key;
                shape(table + (long) k * CORNER * 4, shapes + (long) kind * CORNER * 4, w.kind, k * 5, wide, high);
            }
            long to = w.copy + (long) r * FACE;
            MemoryUtil.memCopy(at + (long) rect[r * 4] * FACE, to, FACE);
            MemoryUtil.memPutInt(to + 20, kind);
        }
        int bytes = rects * FACE + kinds * CORNER * 4;
        if (bytes >= had) return -1;
        MemoryUtil.memCopy(w.copy, at, bytes);
        return bytes;
    }

    private static void shape(long from, long to, float[] kind, int o, int wide, int high) {
        MemoryUtil.memCopy(from, to, CORNER * 4L);
        if (wide == 1 && high == 1) return;
        for (int c = 0; c < 4; c++) {
            long p = to + (long) c * CORNER;
            int x = MemoryUtil.memGetFloat(p) == 0 ? 0 : wide, z = MemoryUtil.memGetFloat(p + 8) == 0 ? 0 : high;
            MemoryUtil.memPutFloat(p, x);
            MemoryUtil.memPutFloat(p + 8, z);
            // The texture's near edge, the size of one repetition, and how many there are up to this corner.
            MemoryUtil.memPutFloat(p + 12, kind[o + 1]);
            MemoryUtil.memPutFloat(p + 16, kind[o + 3]);
            MemoryUtil.memPutFloat(p + 20, kind[o + 2] - kind[o + 1]);
            MemoryUtil.memPutFloat(p + 24, kind[o + 4] - kind[o + 3]);
            MemoryUtil.memPutInt(p + 28, MARK << 16 | z << 8 | x);
        }
    }

    public static String stats() {
        return String.format(Locale.ROOT, "Water sheets: %s; %d sections with %d faces for %d, %d sections are more than a sheet",
                !Feature.WATER_SHEETS.on() ? "off" : !asked ? "on after a restart" : shader ? "on" : "not possible, the land's shader is not the known one", joined.sum(), after.sum(), before.sum(), left.sum());
    }
}
