package com.mojang.blaze3d.vertex;

import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * Finished vertices and, when they were sorted, their indices: Antimatter's own class in place of 1.20.1's
 * RenderedBuffer, with the methods of both that and the later MeshData, so the game and the shared source use one thing.
 */
public class MeshData implements AutoCloseable {
    private static final ByteBuffer NOTHING = MemoryUtil.memAlloc(4).limit(0);

    private final ByteBufferBuilder.Result vertexBuffer;
    private ByteBufferBuilder.Result indexBuffer;
    private DrawState drawState;

    public MeshData(ByteBufferBuilder.Result vertices, DrawState state) {
        vertexBuffer = vertices;
        drawState = state;
    }

    MeshData(ByteBufferBuilder.Result vertices, ByteBufferBuilder.Result indices, DrawState state) {
        this(vertices, state);
        indexBuffer = indices;
    }

    public ByteBuffer vertexBuffer() { return vertexBuffer == null ? NOTHING : vertexBuffer.byteBuffer(); }

    /** Null when the quads are drawn in the order they were written. */
    public ByteBuffer indexBuffer() { return indexBuffer == null ? null : indexBuffer.byteBuffer(); }

    /** The indices with their memory, for who takes them over. */
    public ByteBufferBuilder.Result indexResult() { return indexBuffer; }

    public DrawState drawState() { return drawState; }

    public boolean isEmpty() { return drawState.vertexCount == 0; }

    /** Sorts the quads and keeps what is needed to sort them again. Null when these are not quads. */
    public SortState sortQuads(ByteBufferBuilder memory, VertexSorting sorting) {
        if (drawState.mode != VertexFormat.Mode.QUADS) return null;
        SortState s = new SortState(centres(vertexBuffer(), drawState.vertexCount, drawState.format), drawState.indexType, drawState.mode, drawState.vertexCount, sorting);
        indexBuffer = s.buildSortedIndexBuffer(memory, sorting);
        drawState = new DrawState(drawState.format, drawState.vertexCount, drawState.indexCount, drawState.mode, drawState.indexType, drawState.indexOnly, false);
        return s;
    }

    /** For a buffer drawn immediately. No retained geometry or resort state. */
    public void sortForUpload(ByteBufferBuilder memory, VertexSorting sorting) {
        if (drawState.mode != VertexFormat.Mode.QUADS) return;
        int count = drawState.vertexCount / 4;
        int[] order = ee.vance.antimatter.fx.RadixSort.upload(sorting, vertexBuffer(), drawState.format.getVertexSize(), count);
        if (order == null) {
            sortQuads(memory, sorting);
            return;
        }
        indexBuffer = SortState.write(memory, drawState.indexType, order, count);
        drawState = new DrawState(drawState.format, drawState.vertexCount, drawState.indexCount, drawState.mode, drawState.indexType, drawState.indexOnly, false);
    }

    /** The middle between a quad's first and third corner, as the game computes it. */
    static Vector3f[] centres(ByteBuffer vertices, int count, VertexFormat format) {
        int stride = format.getVertexSize(), quads = count / 4;
        long at = MemoryUtil.memAddress(vertices), third = 2L * stride;
        Vector3f[] out = new Vector3f[quads];
        for (int i = 0; i < quads; i++, at += 4L * stride) {
            out[i] = new Vector3f((MemoryUtil.memGetFloat(at) + MemoryUtil.memGetFloat(at + third)) / 2.0F,
                    (MemoryUtil.memGetFloat(at + 4) + MemoryUtil.memGetFloat(at + third + 4)) / 2.0F,
                    (MemoryUtil.memGetFloat(at + 8) + MemoryUtil.memGetFloat(at + third + 8)) / 2.0F);
        }
        return out;
    }

    @Override
    public void close() {
        if (vertexBuffer != null) vertexBuffer.close();
        if (indexBuffer != null) indexBuffer.close();
    }

    /** 1.20.1's name for {@link #close}. */
    public void release() { close(); }

    /** indexOnly and sequentialIndex are what 1.20.1's upload asks for; the rest is the same in every version. */
    public record DrawState(VertexFormat format, int vertexCount, int indexCount, VertexFormat.Mode mode, VertexFormat.IndexType indexType,
                            boolean indexOnly, boolean sequentialIndex) {
        public DrawState(VertexFormat format, int vertexCount, int indexCount, VertexFormat.Mode mode, VertexFormat.IndexType indexType) {
            this(format, vertexCount, indexCount, mode, indexType, false, true);
        }

        public int vertexBufferSize() { return vertexCount * format.getVertexSize(); }
    }

    /** What sorting again needs. mode, vertices and sorting are for 1.20.1's way of doing it. */
    public record SortState(Vector3f[] centroids, VertexFormat.IndexType indexType, VertexFormat.Mode mode, int vertices, VertexSorting sorting) {
        public ByteBufferBuilder.Result buildSortedIndexBuffer(ByteBufferBuilder memory, VertexSorting by) {
            int[] order = by.sort(centroids);
            return write(memory, indexType, order, order.length);
        }

        private static ByteBufferBuilder.Result write(ByteBufferBuilder memory, VertexFormat.IndexType indexType, int[] order, int count) {
            boolean small = indexType == VertexFormat.IndexType.SHORT;
            long at = memory.reserve(count * 6 * indexType.bytes);
            for (int i = 0; i < count; i++) {
                int v = order[i] * 4;
                if (small) {
                    MemoryUtil.memPutInt(at, v & 0xFFFF | v + 1 << 16);
                    MemoryUtil.memPutInt(at + 4, v + 2 & 0xFFFF | v + 2 << 16);
                    MemoryUtil.memPutInt(at + 8, v + 3 & 0xFFFF | v << 16);
                    at += 12;
                } else {
                    MemoryUtil.memPutInt(at, v);
                    MemoryUtil.memPutInt(at + 4, v + 1);
                    MemoryUtil.memPutInt(at + 8, v + 2);
                    MemoryUtil.memPutInt(at + 12, v + 2);
                    MemoryUtil.memPutInt(at + 16, v + 3);
                    MemoryUtil.memPutInt(at + 20, v);
                    at += 24;
                }
            }
            return memory.build();
        }
    }
}
