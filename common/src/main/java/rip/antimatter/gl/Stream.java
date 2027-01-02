package rip.antimatter.gl;

import rip.antimatter.core.Mem;
import rip.antimatter.frame.Retirement;
import org.lwjgl.opengl.*;

import java.nio.ByteBuffer;

/** A ring in graphics memory for vertices that are drawn once. Written without ever waiting for the card, except when the ring is full of work it has not done yet. */
final class Stream {
    private static final int PARTS = 4;
    private int buffer, size;
    private ByteBuffer map;
    private long address;
    private final GLSync[] fences = new GLSync[PARTS];
    private final long[] serials = new long[PARTS];
    private int part, at;
    private boolean persistent, ranges;

    /** Makes room for so many bytes. The result is where to write, or 0: then write to {@link #scratch}. */
    long begin(int bytes) {
        if (buffer == 0 || bytes > size / PARTS) make(Math.max(1 << 22, Integer.highestOneBit(bytes * 2 - 1) * PARTS));
        else GL15.glBindBuffer(34962, buffer);
        int each = size / PARTS;
        if (at + bytes > (part + 1) * each) {
            if (persistent && !Retirement.grouped()) fences[part] = GL32.glFenceSync(37143, 0);
            part = (part + 1) % PARTS;
            at = part * each;
            if (persistent) {
                // If a range wraps in the same frame or is still in flight, orphan the old store.
                if (!Retirement.complete(serials[part])) {
                    make(size);
                    java.util.Arrays.fill(serials, 0);
                }
                GLSync f = fences[part];
                if (f != null) {
                    while (GL32.glClientWaitSync(f, 1, 1000000000L) == 37147) Thread.yield();
                    GL32.glDeleteSync(f);
                    fences[part] = null;
                }
            } else if (part == 0) {
                GL15.glBufferData(34962, (long) size, 35040); // a fresh piece of memory; the old one stays with the draws that use it
            }
        }
        start = at;
        at += bytes + 31 & ~31;
        if (persistent) {
            if (Retirement.grouped()) serials[part] = Retirement.use();
            return address + start;
        }
        if (ranges) {
            map = GL30.glMapBufferRange(34962, start, bytes, 2 | 4 | 32, map);
            if (map != null) return Mem.address(map);
            ranges = false;
        }
        if (scratch == null || scratch.capacity() < bytes) scratch = org.lwjgl.BufferUtils.createByteBuffer(Math.max(bytes * 2, 1 << 16));
        return 0;
    }

    ByteBuffer scratch;
    /** First byte of what was asked for last. */
    int start;

    /** The bytes are written. The buffer stays bound. */
    void end(int bytes) {
        if (persistent) return;
        if (ranges) {
            GL15.glUnmapBuffer(34962);
            return;
        }
        scratch.clear();
        scratch.limit(bytes);
        GL15.glBufferSubData(34962, (long) start, scratch);
    }

    private void make(int bytes) {
        ContextCapabilities c = GLContext.getCapabilities();
        if (buffer != 0) {
            for (int i = 0; i < PARTS; i++) if (fences[i] != null) { GL32.glDeleteSync(fences[i]); fences[i] = null; }
            GL15.glDeleteBuffers(buffer);
        }
        java.util.Arrays.fill(serials, 0);
        size = bytes;
        part = at = 0;
        map = null;
        buffer = GL15.glGenBuffers();
        GL15.glBindBuffer(34962, buffer);
        persistent = c.GL_ARB_buffer_storage && c.OpenGL32 && !Boolean.getBoolean("antimatter.gl.noPersistent");
        ranges = c.OpenGL30 || c.GL_ARB_map_buffer_range;
        if (persistent) {
            ARBBufferStorage.glBufferStorage(34962, (long) size, 2 | 64 | 128);
            map = GL30.glMapBufferRange(34962, 0, size, 2 | 64 | 128, null);
            if (map != null) {
                address = Mem.address(map);
                return;
            }
            persistent = false; // cannot be resized any more, so take another one
            GL15.glDeleteBuffers(buffer);
            buffer = GL15.glGenBuffers();
            GL15.glBindBuffer(34962, buffer);
        }
        GL15.glBufferData(34962, (long) size, 35040);
    }
}
