package com.mojang.blaze3d.vertex;

import org.lwjgl.system.MemoryUtil;

import java.lang.ref.Cleaner;
import java.nio.ByteBuffer;

/**
 * Antimatter's own growing block of native memory for vertices and indices, with the outline later Minecraft versions
 * use: bytes are reserved at the end, and what was written since the last piece becomes the next piece. A piece stays
 * readable until it is closed; when the last one is closed the block starts over.
 */
public class ByteBufferBuilder implements AutoCloseable {
    private static final MemoryUtil.MemoryAllocator MEMORY = MemoryUtil.getAllocator(false);
    private static final int BIGGEST_STEP = 1 << 21;
    private static final Cleaner CLEANER = Cleaner.create();

    /** The block's address, apart from the owner so it can still be freed when the owner is gone. */
    private static final class Block implements Runnable {
        long address;
        @Override public void run() {
            if (address != 0) MEMORY.free(address);
            address = 0;
        }
    }

    private final Block block = new Block();
    long pointer;
    private int capacity;
    private int writeOffset;
    private int nextResultOffset;
    private int resultCount;
    private int generation;

    public ByteBufferBuilder(int bytes) {
        capacity = Math.max(64, bytes);
        pointer = block.address = MEMORY.malloc(capacity);
        if (pointer == 0) throw new OutOfMemoryError("No memory for " + capacity + " bytes of vertices");
    }

    /** For blocks this Minecraft version never closes: freed once nothing can reach them any more. */
    ByteBufferBuilder freeWhenLost() {
        CLEANER.register(this, block);
        return this;
    }

    /** Room for this many bytes at the end. The address is good until the next call. */
    public long reserve(int bytes) {
        int at = writeOffset, end = at + bytes;
        if (end > capacity) grow(end);
        writeOffset = end;
        return pointer + at;
    }

    private void grow(int needed) {
        checkOpen();
        int bigger = Math.max(needed, capacity + Math.min(capacity, BIGGEST_STEP));
        long moved = MEMORY.realloc(pointer, bigger);
        if (moved == 0) throw new OutOfMemoryError("No memory to grow vertices from " + capacity + " to " + bigger + " bytes");
        pointer = block.address = moved;
        capacity = bigger;
    }

    /** Everything reserved since the last piece, or null when that is nothing. */
    public Result build() {
        checkOpen();
        int from = nextResultOffset, length = writeOffset - from;
        if (length == 0) return null;
        nextResultOffset = writeOffset;
        resultCount++;
        return new Result(from, length, generation);
    }

    public void clear() { discard(); }

    /** Drops all pieces. What was reserved but not built yet moves to the front. */
    public void discard() {
        checkOpen();
        if (resultCount > 0) startOver();
    }

    /** Drops everything, also what was not built. */
    void reset() {
        nextResultOffset = writeOffset;
        startOver();
    }

    private void startOver() {
        int left = writeOffset - nextResultOffset;
        if (left > 0) MemoryUtil.memCopy(pointer + nextResultOffset, pointer, left);
        writeOffset = left;
        nextResultOffset = 0;
        resultCount = 0;
        generation++;
    }

    @Override
    public void close() {
        if (pointer == 0) return;
        block.run();
        pointer = 0;
        generation++;
    }

    private void checkOpen() {
        if (pointer == 0) throw new IllegalStateException("These vertices were freed already");
    }

    public class Result implements AutoCloseable {
        private final int from, length, born;
        private boolean closed;

        Result(int from, int length, int born) {
            this.from = from;
            this.length = length;
            this.born = born;
        }

        public ByteBuffer byteBuffer() {
            if (born != generation) throw new IllegalStateException("These vertices were dropped already");
            return MemoryUtil.memByteBuffer(pointer + from, length);
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (born == generation && --resultCount <= 0) startOver();
        }
    }
}
