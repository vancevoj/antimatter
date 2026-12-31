package com.mojang.blaze3d.vertex;

import net.minecraft.util.Mth;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

/**
 * Antimatter's own vertex writer in place of 1.20.1's. That one keeps a position in the format and asks it for every
 * element; this one knows where each element goes and writes it there. The game's calls (begin, vertex ... endVertex,
 * end) and those of later versions (a builder made for one mesh, addVertex, setColor ...) both work, and give the same bytes.
 */
public class BufferBuilder extends DefaultedVertexConsumer implements BufferVertexConsumer {
    static final int POSITION = 0, COLOR = 1, UV0 = 2, UV1 = 3, UV2 = 4, NORMAL = 5;

    /** Where the elements of a format are, worked out once per format. */
    static final class Layout {
        final int[] offsets = new int[6];
        final int toFill;
        final boolean fast, full;

        Layout(VertexFormat f) {
            int at = 0, mask = 0;
            for (VertexFormatElement e : f.getElements()) {
                int id = id(e);
                if (id >= 0) {
                    offsets[id] = at;
                    mask |= 1 << id;
                }
                at += e.getByteSize();
            }
            toFill = mask & ~(1 << POSITION);
            full = f == DefaultVertexFormat.NEW_ENTITY;
            fast = full || f == DefaultVertexFormat.BLOCK;
        }

        /** The number later versions give an element, -1 for padding and anything else the game's own calls never write. */
        static int id(VertexFormatElement e) {
            return switch (e.getUsage()) {
                case POSITION -> POSITION;
                case COLOR -> COLOR;
                case NORMAL -> NORMAL;
                case UV -> e.getIndex() <= 2 ? UV0 + e.getIndex() : -1;
                default -> -1;
            };
        }

        static Layout of(VertexFormat f) {
            Object known = f.antimatter$layout;
            if (known == null) f.antimatter$layout = known = new Layout(f);
            return (Layout) known;
        }
    }

    private final ByteBufferBuilder buffer;
    private long vertexPointer = -1L;
    private int vertices;
    private VertexFormat format;
    private VertexFormat.Mode mode;
    private boolean fastFormat;
    private boolean fullFormat;
    private int vertexSize;
    private int initialElementsToFill;
    private int[] offsetsByElement;
    private int elementsToFill;
    private boolean building;
    private Vector3f[] centres;
    private VertexSorting sorting;
    private boolean indexOnly;

    /** 1.20.1: one builder used again and again, begin() starts a mesh. */
    public BufferBuilder(int size) {
        buffer = new ByteBufferBuilder(size).freeWhenLost();
    }

    /** Later versions: a builder for one mesh in memory that is kept. */
    public BufferBuilder(ByteBufferBuilder memory, VertexFormat.Mode mode, VertexFormat format) {
        buffer = memory;
        begin(mode, format);
    }

    public ByteBufferBuilder memory() { return buffer; }

    public void begin(VertexFormat.Mode m, VertexFormat f) {
        if (building) throw new IllegalStateException("Already building!");
        building = true;
        mode = m;
        if (format != f) {
            Layout l = Layout.of(f);
            format = f;
            vertexSize = f.getVertexSize();
            offsetsByElement = l.offsets;
            initialElementsToFill = l.toFill;
            fastFormat = l.fast;
            fullFormat = l.full;
        }
        vertexPointer = -1L;
        vertices = 0;
        elementsToFill = 0;
    }

    public boolean building() { return building; }

    public boolean isCurrentBatchEmpty() { return vertices == 0; }

    private void ensureBuilding() {
        if (!building) throw new IllegalStateException("Not building!");
    }

    /** Lines are written once and stored twice; the copy is made when the next vertex starts or the mesh ends. */
    private void endLastVertex() {
        if (vertices == 0) return;
        if (elementsToFill != 0) throw new IllegalStateException("Not filled all elements of the vertex");
        if (mode == VertexFormat.Mode.LINES || mode == VertexFormat.Mode.LINE_STRIP) {
            long copy = buffer.reserve(vertexSize);
            MemoryUtil.memCopy(copy - vertexSize, copy, vertexSize);
            vertices++;
        }
    }

    private long beginVertex() {
        ensureBuilding();
        endLastVertex();
        vertices++;
        return vertexPointer = buffer.reserve(vertexSize);
    }

    private long element(int id) {
        int left = elementsToFill & ~(1 << id);
        if (left == elementsToFill) return -1L; // not in this format, or written already
        elementsToFill = left;
        return vertexPointer + offsetsByElement[id];
    }

    private void position(float x, float y, float z) {
        long at = beginVertex() + offsetsByElement[POSITION];
        elementsToFill = initialElementsToFill;
        MemoryUtil.memPutFloat(at, x);
        MemoryUtil.memPutFloat(at + 4, y);
        MemoryUtil.memPutFloat(at + 8, z);
        if (defaultColorSet) {
            long c = element(COLOR);
            if (c != -1L) MemoryUtil.memPutInt(c, defaultR & 255 | (defaultG & 255) << 8 | (defaultB & 255) << 16 | defaultA << 24);
        }
    }

    private void abgr(int packed) {
        long at = element(COLOR);
        if (at != -1L) MemoryUtil.memPutInt(at, packed);
    }

    private void shorts(int id, int packed) {
        long at = element(id);
        if (at != -1L) MemoryUtil.memPutInt(at, packed);
    }

    private static byte unit(float n) { return (byte) (int) (Mth.clamp(n, -1.0F, 1.0F) * 127.0F); }

    private static void normal(long at, float x, float y, float z) {
        MemoryUtil.memPutByte(at, unit(x));
        MemoryUtil.memPutByte(at + 1, unit(y));
        MemoryUtil.memPutByte(at + 2, unit(z));
    }

    private static int abgrOf(int argb) { return argb & 0xFF00FF00 | (argb & 255) << 16 | argb >> 16 & 255; }

    /** The game's own rounding: cut off, then the low byte. */
    private static int abgrOf(float r, float g, float b, float a) {
        return (int) (r * 255.0F) & 255 | ((int) (g * 255.0F) & 255) << 8 | ((int) (b * 255.0F) & 255) << 16 | (int) (a * 255.0F) << 24;
    }

    // ---- 1.20.1's calls

    @Override
    public VertexConsumer vertex(double x, double y, double z) {
        position((float) x, (float) y, (float) z);
        return this;
    }

    @Override
    public VertexConsumer color(int r, int g, int b, int a) {
        if (defaultColorSet) throw new IllegalStateException();
        abgr(r & 255 | (g & 255) << 8 | (b & 255) << 16 | a << 24);
        return this;
    }

    @Override
    public VertexConsumer color(int argb) {
        if (defaultColorSet) throw new IllegalStateException();
        abgr(abgrOf(argb));
        return this;
    }

    @Override
    public VertexConsumer uv(float u, float v) {
        long at = element(UV0);
        if (at != -1L) {
            MemoryUtil.memPutFloat(at, u);
            MemoryUtil.memPutFloat(at + 4, v);
        }
        return this;
    }

    @Override
    public VertexConsumer overlayCoords(int u, int v) {
        shorts(UV1, u & 0xFFFF | v << 16);
        return this;
    }

    @Override
    public VertexConsumer overlayCoords(int packed) {
        shorts(UV1, packed);
        return this;
    }

    @Override
    public VertexConsumer uv2(int u, int v) {
        shorts(UV2, u & 0xFFFF | v << 16);
        return this;
    }

    @Override
    public VertexConsumer uv2(int packed) {
        shorts(UV2, packed);
        return this;
    }

    @Override
    public VertexConsumer normal(float x, float y, float z) {
        long at = element(NORMAL);
        if (at != -1L) normal(at, x, y, z);
        return this;
    }

    @Override
    public void endVertex() {
        if (elementsToFill != 0) throw new IllegalStateException("Not filled all elements of the vertex");
    }

    @Override
    public void vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v, int overlay, int light, float nx, float ny, float nz) {
        if (defaultColorSet) throw new IllegalStateException();
        whole(x, y, z, abgrOf(r, g, b, a), u, v, overlay, light, nx, ny, nz);
    }

    private void whole(float x, float y, float z, int abgr, float u, float v, int overlay, int light, float nx, float ny, float nz) {
        if (!fastFormat) {
            position(x, y, z);
            abgr(abgr);
            uv(u, v);
            shorts(UV1, overlay);
            shorts(UV2, light);
            normal(nx, ny, nz);
            return;
        }
        long at = beginVertex();
        MemoryUtil.memPutFloat(at, x);
        MemoryUtil.memPutFloat(at + 4, y);
        MemoryUtil.memPutFloat(at + 8, z);
        MemoryUtil.memPutInt(at + 12, abgr);
        MemoryUtil.memPutFloat(at + 16, u);
        MemoryUtil.memPutFloat(at + 20, v);
        at += 24;
        if (fullFormat) {
            MemoryUtil.memPutInt(at, overlay);
            at += 4;
        }
        MemoryUtil.memPutInt(at, light);
        normal(at + 4, nx, ny, nz);
    }

    // ---- piece by piece, as some mods write

    @Override
    public VertexFormatElement currentElement() {
        ensureBuilding();
        var list = format.getElements();
        if (elementsToFill != 0) {
            for (VertexFormatElement e : list) {
                int id = Layout.id(e);
                if (id >= 0 && (elementsToFill & 1 << id) != 0) return e;
            }
        }
        return list.get(0);
    }

    /** Where the current element of the vertex is. The first one starts the vertex. */
    private long current() {
        if (elementsToFill == 0) {
            beginVertex();
            elementsToFill = initialElementsToFill | 1 << POSITION;
        }
        return vertexPointer + offsetsByElement[Layout.id(currentElement())];
    }

    @Override
    public void nextElement() {
        current();
        elementsToFill &= ~(1 << Layout.id(currentElement()));
    }

    @Override public void putByte(int offset, byte v) { MemoryUtil.memPutByte(current() + offset, v); }
    @Override public void putShort(int offset, short v) { MemoryUtil.memPutShort(current() + offset, v); }
    @Override public void putFloat(int offset, float v) { MemoryUtil.memPutFloat(current() + offset, v); }

    /** Whole vertices made elsewhere, in this builder's format (a method Forge adds). */
    public void putBulkData(java.nio.ByteBuffer made) {
        ensureBuilding();
        endLastVertex();
        int bytes = made.remaining();
        if (bytes < vertexSize) return;
        long at = buffer.reserve(bytes);
        MemoryUtil.memCopy(MemoryUtil.memAddress(made), at, bytes);
        vertices += bytes / vertexSize;
        vertexPointer = at + bytes - vertexSize;
        elementsToFill = 0;
    }

    // ---- the calls of later versions

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        position(x, y, z);
        return this;
    }

    @Override
    public void addVertex(float x, float y, float z, int argb, float u, float v, int overlay, int light, float nx, float ny, float nz) {
        if (defaultColorSet) throw new IllegalStateException();
        whole(x, y, z, abgrOf(argb), u, v, overlay, light, nx, ny, nz);
    }

    // ---- sorting, 1.20.1's way

    public void setQuadSorting(VertexSorting by) {
        if (mode != VertexFormat.Mode.QUADS) return;
        sorting = by;
        if (centres == null && vertices > 0) {
            ensureBuilding();
            long first = vertexPointer - (long) (vertices - 1) * vertexSize;
            centres = MeshData.centres(MemoryUtil.memByteBuffer(first, vertices * vertexSize), vertices, format);
        }
    }

    public MeshData.SortState getSortState() {
        return new MeshData.SortState(centres, VertexFormat.IndexType.least(mode.indexCount(vertices)), mode, vertices, sorting);
    }

    /** Only the order is made again: the vertices are on the graphics card already. */
    public void restoreSortState(MeshData.SortState s) {
        mode = s.mode();
        vertices = s.vertices();
        centres = s.centroids();
        sorting = s.sorting();
        indexOnly = true;
    }

    // ---- the finished mesh

    /** Null when nothing was written. */
    public MeshData endOrDiscardIfEmpty() {
        ensureBuilding();
        if (vertices != 0) return end();
        reset();
        return null;
    }

    public MeshData end() {
        ensureBuilding();
        if (!indexOnly) endLastVertex();
        int n = vertices, indices = mode.indexCount(n);
        VertexFormat.IndexType type = VertexFormat.IndexType.least(indices);
        ByteBufferBuilder.Result verts = indexOnly || n == 0 ? null : buffer.build(), order = null;
        if (centres != null && sorting != null && n != 0) {
            order = new MeshData.SortState(centres, type, mode, n, sorting).buildSortedIndexBuffer(buffer, sorting);
        }
        MeshData mesh = new MeshData(verts, order, new MeshData.DrawState(format, n, indices, mode, type, indexOnly, order == null));
        reset();
        return mesh;
    }

    public MeshData build() { return endOrDiscardIfEmpty(); }

    public MeshData buildOrThrow() {
        MeshData m = endOrDiscardIfEmpty();
        if (m == null) throw new IllegalStateException("BufferBuilder was empty");
        return m;
    }

    private void reset() {
        building = false;
        vertices = 0;
        elementsToFill = 0;
        vertexPointer = -1L;
        centres = null;
        sorting = null;
        indexOnly = false;
    }

    public void clear() { buffer.reset(); }

    public void discard() { buffer.reset(); }
}
