package rip.antimatter.gpu;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryUtil;

import java.nio.IntBuffer;

/**
 * A reusable list of indexed draws, kept off-heap in the struct-of-arrays form glMultiDrawElementsBaseVertex takes,
 * so executing it costs one call and no copying. {@link #writeIndirect} produces the indirect-command form (renderpearl
 * Vulkan, or GL 4.3) from the same list. Fill, draw, {@link #clear()}, repeat; grows only when it must.
 */
public final class MultiDraw implements AutoCloseable {
    private IntBuffer counts;
    private PointerBuffer offsets;
    private IntBuffer baseVertices;
    private int size;

    public MultiDraw(int capacity) {
        alloc(Math.max(1, capacity));
    }

    private void alloc(int cap) {
        IntBuffer c = MemoryUtil.memAllocInt(cap);
        PointerBuffer o = MemoryUtil.memAllocPointer(cap);
        IntBuffer b = MemoryUtil.memAllocInt(cap);
        if (counts != null) {
            for (int i = 0; i < size; i++) {
                c.put(i, counts.get(i));
                o.put(i, offsets.get(i));
                b.put(i, baseVertices.get(i));
            }
            free();
        }
        counts = c;
        offsets = o;
        baseVertices = b;
    }

    /** One draw: {@code count} indices starting {@code indexByteOffset} bytes into the index buffer. */
    public void add(int count, long indexByteOffset, int baseVertex) {
        if (size == counts.capacity()) {
            alloc(size * 2);
        }
        counts.put(size, count);
        offsets.put(size, indexByteOffset);
        baseVertices.put(size, baseVertex);
        size++;
    }

    public int size() {
        return size;
    }

    public int count(int i) {
        return counts.get(i);
    }

    public long offset(int i) {
        return offsets.get(i);
    }

    public int baseVertex(int i) {
        return baseVertices.get(i);
    }

    public void clear() {
        size = 0;
    }

    public long countsAddress() {
        return MemoryUtil.memAddress(counts);
    }

    public long offsetsAddress() {
        return MemoryUtil.memAddress(offsets);
    }

    public long baseVerticesAddress() {
        return MemoryUtil.memAddress(baseVertices);
    }

    /**
     * Writes the draws as 20-byte indexed indirect commands (count, 1 instance, first index, base vertex, base
     * instance 0) at {@code address}, for {@link RenderPass#drawIndexedIndirect}. Returns the bytes written.
     */
    public long writeIndirect(long address, int indexBytes) {
        for (int i = 0; i < size; i++) {
            long a = address + i * 20L;
            MemoryUtil.memPutInt(a, counts.get(i));
            MemoryUtil.memPutInt(a + 4, 1);
            MemoryUtil.memPutInt(a + 8, (int) (offsets.get(i) / indexBytes));
            MemoryUtil.memPutInt(a + 12, baseVertices.get(i));
            MemoryUtil.memPutInt(a + 16, 0);
        }
        return size * 20L;
    }

    private void free() {
        MemoryUtil.memFree(counts);
        MemoryUtil.memFree(offsets);
        MemoryUtil.memFree(baseVertices);
    }

    @Override
    public void close() {
        if (counts != null) {
            free();
            counts = null;
        }
    }
}
