package ee.vance.antimatter.modern;

import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.api.ShaderBridge;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.lwjgl.system.MemoryUtil;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Two results of building the same section, held against each other: every byte that somebody writes, and nothing else.
 * The game leaves holes in its records (byte 4 and 24 to 31 of a face, 20 to 31 of a corner of a model face): they hold
 * whatever was in the buffer before, so a comparison of all bytes finds differences where there are none.
 */
public final class MeshCheck {
    private static final int FACE = 32, QUAD = 128;
    private static final long P = 0x9E3779B97F4A7C15L;
    private static final long FACE0 = 0xFFFFFF00FFFFFFFFL, CORNER2 = 0xFFFFFFFFL;
    private static final Direction[] DIRS = Direction.values();

    private MeshCheck() {
    }

    /** A result in memory of its own: both builds write into the same buffers, so the first has to be put away before the second starts. */
    public static final class Copy {
        final Layer[] layers = new Layer[ChunkSectionLayer.values().length];
        final BlockEntity[] blockEntities;
        final float[] centers;
        final String sortType;
        /** Bit first * 6 + second: these two sides see each other. */
        final long sight;

        Copy(SectionCompiler.Results r) {
            r.renderedLayers.forEach((layer, mesh) -> layers[layer.ordinal()] = new Layer(mesh));
            blockEntities = r.blockEntities.toArray(new BlockEntity[0]);
            MeshData.SortState s = r.transparencyState;
            centers = s == null ? null : centers(s.centroids());
            sortType = s == null ? null : s.indexType().name();
            sight = sight(r);
        }
    }

    private static final class Layer {
        final int faces, vertices, indices, quads;
        final String type;
        /** Four longs a face, sixteen a model face, the holes emptied. */
        final long[] face, quad;
        final byte[] order;
        final Object sides, undersides;

        Layer(MeshData mesh) {
            MeshData.DrawState d = mesh.drawState();
            vertices = d.vertexCount();
            indices = d.indexCount();
            type = d.indexType() + " " + d.primitiveTopology();
            faces = vertices / 4;
            ByteBuffer b = mesh.vertexBuffer();
            quads = (b.remaining() - faces * FACE) / QUAD;
            face = new long[faces * 4];
            quad = new long[quads * 16];
            long at = MemoryUtil.memAddress(b);
            boolean pack = ShaderBridge.land() != null; // then both sides write the bytes the game leaves free
            for (int i = 0; i < face.length; i += 4, at += FACE) {
                if (pack) face[i + 3] = MemoryUtil.memGetLong(at + 24);
                face[i] = MemoryUtil.memGetLong(at) & FACE0;
                face[i + 1] = MemoryUtil.memGetLong(at + 8);
                face[i + 2] = MemoryUtil.memGetLong(at + 16);
            }
            for (int i = 0; i < quad.length; i += 4, at += 32) {
                quad[i] = MemoryUtil.memGetLong(at);
                quad[i + 1] = MemoryUtil.memGetLong(at + 8);
                quad[i + 2] = MemoryUtil.memGetLong(at + 16) & (pack ? -1L : CORNER2);
                if (pack) quad[i + 3] = MemoryUtil.memGetLong(at + 24);
            }
            ByteBuffer o = mesh.indexBuffer();
            order = o == null ? null : new byte[o.remaining()];
            if (o != null) o.get(o.position(), order);
            sides = mesh.antimatter$faces;
            undersides = mesh.antimatter$undersides;
        }

        /** What a face looks like, whatever number its model face has. */
        long look(int i) {
            int q = (int) (face[i * 4 + 2] >>> 32);
            long h = (face[i * 4] * P + face[i * 4 + 1]) * P + (face[i * 4 + 2] & 0xFFFFFFFFL);
            if (q < 0 || q >= quads) return ~h;
            for (int k = 0; k < 16; k++) h = (h ^ h >>> 29) * P + quad[q * 16 + k];
            h = (h ^ h >>> 29) * P + face[i * 4 + 3];
            return h;
        }

        String face(int i, RenderSectionRegion region) {
            long a = face[i * 4], b = face[i * 4 + 1], c = face[i * 4 + 2];
            int p = (int) a, q = (int) (c >>> 32), bright = (int) b;
            float x = ((p & 255) - 7) / 15F, y = ((p >> 8 & 255) - 7) / 15F, z = ((p >> 16 & 255) - 7) / 15F;
            int bx = Math.round(x), by = Math.round(y), bz = Math.round(z);
            long light = b >>> 32 | c << 32;
            StringBuilder s = new StringBuilder(String.format(Locale.ROOT, "face %d in block %d %d %d", i, bx, by, bz));
            if (region != null) {
                BlockPos at = new BlockPos((region.minSectionX + 1) * 16 + bx, (region.minSectionY + 1) * 16 + by, (region.minSectionZ + 1) * 16 + bz);
                try {
                    s.append(" (").append(at.toShortString()).append(": ").append(region.getBlockState(at)).append(')');
                } catch (RuntimeException e) {
                    s.append(" (outside)");
                }
            }
            if (x != bx || y != by || z != bz) s.append(String.format(Locale.ROOT, " moved to %.3f %.3f %.3f", x, y, z));
            s.append(String.format(Locale.ROOT, ", colour %06x, brightness %d %d %d %d, light", Integer.reverseBytes((int) (a >>> 40) << 8) & 0xFFFFFF, bright & 255, bright >> 8 & 255, bright >> 16 & 255, bright >>> 24));
            for (int k = 0; k < 4; k++) s.append(String.format(Locale.ROOT, " %d/%d", light >>> k * 16 & 255, light >>> k * 16 + 8 & 255));
            s.append(", model face ").append(q);
            if (q < 0 || q >= quads) return s.append(" (there is none)").toString();
            for (int k = 0; k < 4; k++) {
                int o = q * 16 + k * 4;
                s.append(String.format(Locale.ROOT, " [%s %s %s uv %s %s]", low(quad[o]), high(quad[o]), low(quad[o + 1]), high(quad[o + 1]), low(quad[o + 2])));
            }
            return s.toString();
        }
    }

    private static float low(long v) {
        return Float.intBitsToFloat((int) v);
    }

    private static float high(long v) {
        return Float.intBitsToFloat((int) (v >>> 32));
    }

    private static float[] centers(CompactVectorArray a) {
        float[] out = new float[a.size() * 3];
        for (int i = 0; i < a.size(); i++) {
            out[i * 3] = a.getX(i);
            out[i * 3 + 1] = a.getY(i);
            out[i * 3 + 2] = a.getZ(i);
        }
        return out;
    }

    private static long sight(SectionCompiler.Results r) {
        long bits = 0;
        for (Direction a : DIRS) for (Direction b : DIRS) if (r.visibilitySet.visibilityBetween(a, b)) bits |= 1L << a.ordinal() * 6 + b.ordinal();
        return bits;
    }

    /** Null: the same. Otherwise everything that differs, in words. The region (may be null) gives the blocks their names. */
    public static String compare(Copy game, Copy ours, RenderSectionRegion region) {
        StringBuilder s = new StringBuilder();
        for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
            Layer a = game.layers[layer.ordinal()], b = ours.layers[layer.ordinal()];
            if (a == null && b == null) continue;
            if (a == null || b == null) {
                Layer there = a == null ? b : a;
                s.append(layer).append(": only ").append(a == null ? "ours" : "the game").append(" has it, ").append(there.faces).append(" faces, ").append(there.face(0, region)).append('\n');
                continue;
            }
            layer(s, layer.toString(), a, b, region);
        }
        if (game.sight != ours.sight) s.append("sides that see each other: ").append(Long.toBinaryString(game.sight)).append(", ours ").append(Long.toBinaryString(ours.sight)).append('\n');
        if (!Objects.equals(game.sortType, ours.sortType)) s.append("sort state: ").append(game.sortType).append(", ours ").append(ours.sortType).append('\n');
        else if (!same(game.centers, ours.centers)) s.append("centres of the sorted faces differ").append(first(game.centers, ours.centers)).append('\n');
        BlockEntity[] a = game.blockEntities, b = ours.blockEntities;
        boolean be = a.length == b.length;
        for (int i = 0; be && i < a.length; i++) be = a[i] == b[i];
        if (!be) s.append("block entities: ").append(names(a)).append(", ours ").append(names(b)).append('\n');
        return s.isEmpty() ? null : s.toString().stripTrailing();
    }

    private static void layer(StringBuilder s, String name, Layer a, Layer b, RenderSectionRegion region) {
        if (a.vertices != b.vertices || a.indices != b.indices || !a.type.equals(b.type)) {
            s.append(String.format(Locale.ROOT, "%s: %d corners, %d indices, %s; ours %d, %d, %s%n", name, a.vertices, a.indices, a.type, b.vertices, b.indices, b.type));
        }
        boolean faces = Arrays.equals(a.face, b.face), quads = Arrays.equals(a.quad, b.quad);
        if (!faces || !quads) {
            // which faces does only one of them have?
            Map<Long, int[]> count = new HashMap<>();
            for (int i = 0; i < a.faces; i++) count.computeIfAbsent(a.look(i), k -> new int[1])[0]++;
            int extra = 0, missing = 0, x = -1, m = -1;
            for (int i = 0; i < b.faces; i++) {
                int[] n = count.get(b.look(i));
                if (n != null && n[0] > 0) n[0]--;
                else if (extra++ == 0) x = i;
            }
            for (int i = 0; i < a.faces; i++) {
                int[] n = count.get(a.look(i));
                if (n[0] > 0) {
                    n[0]--;
                    if (missing++ == 0) m = i;
                }
            }
            if (missing > 0) s.append(name).append(": ").append(missing).append(" of ").append(a.faces).append(" faces only in the game's, the first: ").append(a.face(m, region)).append('\n');
            if (extra > 0) s.append(name).append(": ").append(extra).append(" of ").append(b.faces).append(" faces only in ours, the first: ").append(b.face(x, region)).append('\n');
            if (missing == 0 && extra == 0) {
                int i = faces ? -1 : Arrays.mismatch(a.face, b.face) / 4;
                if (i >= 0) s.append(name).append(": the same faces in another order or with other numbers of their model faces, from: ").append(a.face(i, region)).append("; ours ").append(b.face(i, region)).append('\n');
                else s.append(name).append(": the table of model faces differs (").append(a.quads).append(", ours ").append(b.quads).append(") from number ").append(Arrays.mismatch(a.quad, b.quad) / 16).append('\n');
            }
        }
        if (!Arrays.equals(a.order, b.order)) {
            s.append(name).append(": sorted list differs: ").append(a.order == null ? "none" : a.order.length + " bytes").append(", ours ").append(b.order == null ? "none" : b.order.length + " bytes");
            if (a.order != null && b.order != null) s.append(", from byte ").append(Arrays.mismatch(a.order, b.order));
            s.append('\n');
        }
        String d = fields(a.sides, b.sides);
        if (d != null) s.append(name).append(": sides of the faces: ").append(d).append('\n');
        d = fields(a.undersides, b.undersides);
        if (d != null) s.append(name).append(": undersides: ").append(d).append('\n');
    }

    /** Two of our own small records, field by field, whatever fields they have. */
    private static String fields(Object a, Object b) {
        if (a == null && b == null) return null;
        if (a == null || b == null) return "only " + (a == null ? "ours" : "the game's") + " has them";
        for (Field f : a.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            try {
                f.setAccessible(true);
                Object x = f.get(a), y = f.get(b);
                if (Objects.deepEquals(x, y)) continue;
                return f.getName() + " " + text(x) + ", ours " + text(y);
            } catch (IllegalAccessException e) {
                return f.getName() + " cannot be read";
            }
        }
        return null;
    }

    private static String text(Object o) {
        if (o == null || !o.getClass().isArray()) return String.valueOf(o);
        int n = Array.getLength(o);
        StringBuilder s = new StringBuilder("[");
        for (int i = 0; i < Math.min(n, 24); i++) s.append(i == 0 ? "" : " ").append(Array.get(o, i));
        return s.append(n > 24 ? " ... " + n : "").append(']').toString();
    }

    private static boolean same(float[] a, float[] b) {
        return Arrays.equals(a, b);
    }

    private static String first(float[] a, float[] b) {
        if (a == null || b == null) return "";
        int i = Arrays.mismatch(a, b);
        return " from number " + i / 3 + (i < Math.min(a.length, b.length) ? ": " + a[i] + ", ours " + b[i] : ": " + a.length / 3 + " of them, ours " + b.length / 3);
    }

    private static String names(BlockEntity[] a) {
        StringBuilder s = new StringBuilder().append(a.length);
        for (int i = 0; i < Math.min(a.length, 6); i++) s.append(' ').append(a[i] == null ? "null" : a[i].getClass().getSimpleName() + "@" + a[i].getBlockPos().toShortString());
        return s.toString();
    }

    // ---- the same or not, cheap

    // ---- while playing

    public interface Build {
        SectionCompiler.Results build();
    }

    /**
     * Builds a section the game's way and ours and hands out ours. Light and biomes belong to the living world and may
     * change between the two: only a difference that is still there the third time counts.
     */
    public static SectionCompiler.Results both(Build game, Build ours, RenderSectionRegion region, Consumer<String> differs) {
        for (int turn = 0; ; turn++) {
            SectionCompiler.Results r = game.build();
            Copy a = new Copy(r);
            r.release();
            r = ours.build();
            String d = compare(a, new Copy(r), region);
            if (d == null) return r;
            if (turn == 2) {
                differs.accept(d);
                return r;
            }
            r.release();
        }
    }
}
