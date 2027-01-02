package rip.antimatter.modern;

import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * A section built again that looks exactly as before (light that changed around the corner, a block nobody sees, a chunk
 * sent twice) keeps the mesh the graphics card has: nothing is uploaded, no memory changes hands, no list is made anew.
 */
public final class SameMesh {
    private static final Direction[] SIDES = Direction.values();
    private static final ChunkSectionLayer[] LAYERS = ChunkSectionLayer.values();
    private static final LongAdder saved = new LongAdder();

    private SameMesh() {
    }

    /** What a finished section looks like, as one number. Any thread. */
    public static long sum(SectionCompiler.Results r) {
        if (r.antimatter$sum != 0) return r.antimatter$sum; // worked out by whoever built it
        long h = 0x51AF_D7ED_558C_CD35L;
        for (ChunkSectionLayer l : LAYERS) {
            MeshData m = r.renderedLayers.get(l);
            if (m != null) h = layer(h * 31 + l.ordinal(), m, l);
        }
        for (Direction a : SIDES) for (Direction b : SIDES) h = h * 3 + (r.visibilitySet.visibilityBetween(a, b) ? 1 : 2);
        if (r.antimatter$solid != null) for (long w : r.antimatter$solid) h = (h ^ w) * 0x9E3779B97F4A7C15L; // kept with the mesh, see Unseen
        return h == 0 ? 1 : h;
    }

    private static long layer(long h, MeshData mesh, ChunkSectionLayer layer) {
        var draw = mesh.drawState();
        var data = mesh.vertexBuffer();
        if (data == null || draw.format() != layer.vertexFormat()
                || data.remaining() != (long) draw.vertexCount() * draw.format().getVertexSize()) return System.nanoTime();
        long x = h ^ data.remaining(), y = h * 0x9E3779B97F4A7C15L;
        int i = data.position();
        for (; i <= data.limit() - 16; i += 16) {
            x = Long.rotateLeft(x ^ data.getLong(i), 27) * 0xBF58476D1CE4E5B9L + y;
            y = Long.rotateLeft(y ^ data.getLong(i + 8), 31) * 0x94D049BB133111EBL + x;
        }
        while (i < data.limit()) x = (x ^ (data.get(i++) & 255)) * 0x9E3779B97F4A7C15L;
        x ^= y;
        x = (x ^ x >>> 33) * 0xFF51AFD7ED558CCDL;
        return x ^ x >>> 33;
    }

    /**
     * Whether a build that began at {@code start} shows what the section shows already. Then no older build may come
     * after it any more: one that is finished but still waits for the graphics card would put back what was there before.
     */
    public static boolean ends(RenderSection s, SectionCompiler.Results r, long start) {
        synchronized (s) {
            if (start < s.antimatter$newest || !is(s.sectionMesh.get(), r)) return false;
            s.antimatter$newest = start;
            return true;
        }
    }

    /** A mesh is about to be shown: only if none that was begun later is there already. */
    public static boolean may(RenderSection s, long start) {
        if (start < s.antimatter$newest) {
            return false;
        }
        s.antimatter$newest = start;
        return true;
    }

    private static boolean is(SectionMesh now, SectionCompiler.Results r) {
        if (!(now instanceof CompiledSectionMesh m)) {
            if (now != CompiledSectionMesh.EMPTY) return false;
            if (!r.renderedLayers.isEmpty() || !r.blockEntities.isEmpty()) return false;
            return true;
        }
        if (m.antimatter$sum == 0 || m.antimatter$sum != r.antimatter$sum || !entities(m.getRenderableBlockEntities(), r.blockEntities)) return false;
        for (MeshData d : r.renderedLayers.values()) saved.add(d.drawState().vertexCount() * 8L);
        return true;
    }

    private static boolean entities(List<BlockEntity> a, List<BlockEntity> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
        return true;
    }
}
