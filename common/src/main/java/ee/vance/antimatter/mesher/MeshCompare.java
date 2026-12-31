package ee.vance.antimatter.mesher;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.Direction;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Byte-for-byte comparison of two section compile results. Vertex bytes are compared except byte 31 of each 32-byte
 * BLOCK vertex: vanilla never writes that padding byte (it holds whatever the buffer held before).
 */
public final class MeshCompare {
    private MeshCompare() {
    }

    public record Diff(String what, RenderType layer, int vertex, int byteInVertex, float x, float y, float z) {
        @Override
        public String toString() {
            return what + (layer != null ? " layer " + layer.name : "") + (vertex >= 0 ? " vertex " + vertex + " byte " + byteInVertex
                    + String.format(" near (%.2f %.2f %.2f)", x, y, z) : "");
        }
    }

    /** Null when equal. */
    public static Diff compare(SectionCompiler.Results a, SectionCompiler.Results b) {
        if (a.renderedLayers.size() != b.renderedLayers.size()) {
            return new Diff("layer count " + a.renderedLayers.keySet() + " vs " + b.renderedLayers.keySet(), null, -1, -1, 0, 0, 0);
        }
        List<RenderType> ka = new ArrayList<>(a.renderedLayers.keySet());
        List<RenderType> kb = new ArrayList<>(b.renderedLayers.keySet());
        if (!ka.equals(kb)) {
            return new Diff("layer order " + ka + " vs " + kb, null, -1, -1, 0, 0, 0);
        }
        for (Map.Entry<RenderType, MeshData> e : a.renderedLayers.entrySet()) {
            Diff d = compare(e.getKey(), e.getValue(), b.renderedLayers.get(e.getKey()));
            if (d != null) {
                return d;
            }
        }
        if ((a.transparencyState == null) != (b.transparencyState == null)) {
            return new Diff("sort state presence", null, -1, -1, 0, 0, 0);
        }
        if (a.transparencyState != null) {
            Vector3f[] ca = a.transparencyState.centroids();
            Vector3f[] cb = b.transparencyState.centroids();
            if (ca.length != cb.length || a.transparencyState.indexType() != b.transparencyState.indexType()) {
                return new Diff("sort state size", null, -1, -1, 0, 0, 0);
            }
            for (int i = 0; i < ca.length; i++) {
                if (Float.floatToRawIntBits(ca[i].x) != Float.floatToRawIntBits(cb[i].x) || Float.floatToRawIntBits(ca[i].y) != Float.floatToRawIntBits(cb[i].y)
                        || Float.floatToRawIntBits(ca[i].z) != Float.floatToRawIntBits(cb[i].z)) {
                    return new Diff("sort centroid " + i, null, -1, -1, 0, 0, 0);
                }
            }
        }
        for (Direction f : Direction.values()) {
            for (Direction g : Direction.values()) {
                if (a.visibilitySet.visibilityBetween(f, g) != b.visibilitySet.visibilityBetween(f, g)) {
                    return new Diff("visibility " + f + "-" + g, null, -1, -1, 0, 0, 0);
                }
            }
        }
        if (!sameList(a.blockEntities, b.blockEntities)) {
            return new Diff("block entities", null, -1, -1, 0, 0, 0);
        }
        if (!sameList(a.globalBlockEntities, b.globalBlockEntities)) {
            return new Diff("global block entities", null, -1, -1, 0, 0, 0);
        }
        return null;
    }

    private static boolean sameList(List<?> a, List<?> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i) != b.get(i)) {
                return false;
            }
        }
        return true;
    }

    private static Diff compare(RenderType rt, MeshData a, MeshData b) {
        MeshData.DrawState da = a.drawState();
        MeshData.DrawState db = b.drawState();
        if (!da.equals(db)) {
            return new Diff("draw state " + da + " vs " + db, rt, -1, -1, 0, 0, 0);
        }
        ByteBuffer va = a.vertexBuffer();
        ByteBuffer vb = b.vertexBuffer();
        int size = da.format().getVertexSize();
        int n = da.vertexCount();
        if (va.remaining() != vb.remaining() || va.remaining() != n * size) {
            return new Diff("vertex bytes " + va.remaining() + " vs " + vb.remaining(), rt, -1, -1, 0, 0, 0);
        }
        int pa = va.position();
        int pb = vb.position();
        for (int v = 0; v < n; v++) {
            int oa = pa + v * size;
            int ob = pb + v * size;
            for (int k = 0; k < size; k++) {
                if (size == 32 && k == 31) {
                    continue;
                }
                if (va.get(oa + k) != vb.get(ob + k)) {
                    // Point inside the block that owns the quad: its centroid moved a hair against its normal.
                    int q = pa + (v & ~3) * size;
                    float cx = 0;
                    float cy = 0;
                    float cz = 0;
                    for (int c = 0; c < 4; c++) {
                        cx += va.getFloat(q + c * size) / 4f;
                        cy += va.getFloat(q + c * size + 4) / 4f;
                        cz += va.getFloat(q + c * size + 8) / 4f;
                    }
                    if (size == 32) {
                        cx -= va.get(q + 28) / 127f * 0.01f;
                        cy -= va.get(q + 29) / 127f * 0.01f;
                        cz -= va.get(q + 30) / 127f * 0.01f;
                    }
                    return new Diff("vertex byte", rt, v, k, cx, cy, cz);
                }
            }
        }
        ByteBuffer ia = a.indexBuffer();
        ByteBuffer ib = b.indexBuffer();
        if ((ia == null) != (ib == null)) {
            return new Diff("index buffer presence", rt, -1, -1, 0, 0, 0);
        }
        if (ia != null && !ia.equals(ib)) {
            return new Diff("index bytes", rt, -1, -1, 0, 0, 0);
        }
        return null;
    }

    /** Drops written but unbuilt bytes of every layer buffer (after a failed compile), so the next compile starts clean. */
    public static void resetPack(net.minecraft.client.renderer.SectionBufferBuilderPack pack) {
        for (RenderType rt : RenderType.chunkBufferLayers()) {
            ByteBufferBuilder b = pack.buffer(rt);
            var acc = (ee.vance.antimatter.mixin.mesher.ByteBufferBuilderAccess) b;
            acc.antimatter$writeOffset(acc.antimatter$nextResultOffset());
        }
    }
}
