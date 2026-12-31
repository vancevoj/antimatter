package ee.vance.antimatter.mesher;

import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The bytes of a face that Mojang leaves free: byte 4 of its record and the last twelve of each corner.
 * A loader may use them, and its shader reads them then: with Fabric API a colour per corner, which land without it comes
 * out black. A comparison with Mojang's compiler cannot see that, so these bytes are held against what the compiler of
 * this edition writes, face by face, whatever the order of the faces. The last eight bytes of a face are left out: with
 * Fabric API too they hold what was in the buffer before (seen in water: numbers of an old sorted list).
 */
final class Free {
    private Free() {
    }

    /** Of each face, known by its layer, place and corners: its free bytes. */
    static Map<Long, Long> of(SectionCompiler.Results r) {
        Map<Long, Long> out = new HashMap<>();
        r.renderedLayers.forEach((layer, mesh) -> faces(layer, mesh, out));
        return out;
    }

    private static void faces(ChunkSectionLayer layer, MeshData mesh, Map<Long, Long> out) {
        ByteBuffer b = mesh.vertexBuffer();
        int faces = mesh.drawState().vertexCount() / 4, quads = (b.remaining() - faces * Runs.FACE) / Records.QUAD;
        long at = MemoryUtil.memAddress(b), table = at + (long) faces * Runs.FACE;
        for (int i = 0; i < faces; i++, at += Runs.FACE) {
            int q = MemoryUtil.memGetInt(at + 20);
            if (q < 0 || q >= quads) continue;
            long key = mix(layer.ordinal(), MemoryUtil.memGetInt(at)), colours = 0, rest = 0;
            for (int k = 0; k < 4; k++) {
                long c = table + (long) q * Records.QUAD + k * 32L;
                key = mix(mix(mix(key, MemoryUtil.memGetLong(c)), MemoryUtil.memGetLong(c + 8)), MemoryUtil.memGetInt(c + 16));
                colours = mix(colours, MemoryUtil.memGetInt(c + 20));
                rest = mix(rest, MemoryUtil.memGetLong(c + 24));
            }
            // twenty bits for each kind of place, to name it in the report
            long free = MemoryUtil.memGetByte(at + 4) & 0xFFL | (colours & 0xFFFFF) << 20 | (rest & 0xFFFFF) << 40;
            Long before = out.put(key, free);
            if (before != null) out.put(key, before + free); // the same face twice: both count, in any order
        }
    }

    private static String raw(ChunkSectionLayer layer, long face, long quad) {
        StringBuilder s = new StringBuilder(layer.toString());
        for (int i = 0; i < 8; i++) s.append(String.format(Locale.ROOT, " %08x", MemoryUtil.memGetInt(face + i * 4L)));
        for (int k = 0; k < 4; k++) s.append(String.format(Locale.ROOT, " | %08x %08x %08x", MemoryUtil.memGetInt(quad + k * 32L + 20), MemoryUtil.memGetInt(quad + k * 32L + 24), MemoryUtil.memGetInt(quad + k * 32L + 28)));
        return s.toString();
    }

    private static long mix(long h, long v) {
        h = (h ^ v) * 0x9E3779B97F4A7C15L;
        return h ^ h >>> 32;
    }

    /** Null: the same. */
    static String differs(Map<Long, Long> theirs, Map<Long, Long> ours) {
        int wrong = 0, only = 0;
        String raw = "";
        int[] where = new int[3];
        for (var e : ours.entrySet()) {
            Long t = theirs.get(e.getKey());
            if (t == null) only++;
            else if (!t.equals(e.getValue())) {
                wrong++;
                for (int k = 0; k < 3; k++) if (((t ^ e.getValue()) >>> 20 * k & 0xFFFFF) != 0) where[k]++;
            }
        }
        if (wrong == 0 && only == 0 && ours.size() == theirs.size()) return null;
        return String.format(Locale.ROOT, "%d of %d faces have other values in the bytes that this edition's shader may read (alpha of the face %d, colour of the corners %d, end of the corners %d), %d faces only ours has, %d the edition's compiler has",
                wrong, ours.size(), where[0], where[1], where[2], only, theirs.size()) + raw;
    }
}
