package ee.vance.antimatter.gpu.gl;

import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GLCapabilities;

import java.nio.ByteBuffer;

/** Allocation backend for the terrain store. The new store is bound to GL_COPY_WRITE_BUFFER. */
public final class GlBufferInit {
    private GlBufferInit() {}

    /** The caller overwrites [0, copied) by copying the previous store immediately after this call. */
    public static void initialize(GLCapabilities caps, long bytes, long copied) {
        if (caps.glClearBufferData == 0) {
            return; // same behavior on GL versions without buffer clear support
        }
        if (copied < 0 || copied > bytes) {
            throw new IllegalArgumentException("Invalid buffer prefix");
        }
        if (copied == bytes) {
            return;
        }
        if ((bytes & 15) == 0 && copied == 0 || caps.glClearBufferSubData == 0 || bytes < 256) {
            int width = clearWidth(bytes);
            int pattern = width == 16 ? GL30C.GL_RGBA32UI : width == 4 ? GL30C.GL_R32UI : GL30C.GL_R8UI;
            GL43C.glClearBufferData(GL31C.GL_COPY_WRITE_BUFFER, pattern,
                    width == 16 ? GL30C.GL_RGBA_INTEGER : GL30C.GL_RED_INTEGER,
                    width == 1 ? GL11C.GL_UNSIGNED_BYTE : GL11C.GL_UNSIGNED_INT, (ByteBuffer) null);
            return;
        }
        // Round down at the front: a few bytes may also be overwritten by the pending copy. Never round up
        // at the back. Only an unaligned final fragment needs the slow byte pattern.
        long first = floor16(copied);
        long end = floor16(bytes);
        if (first < end) {
            GL43C.glClearBufferSubData(GL31C.GL_COPY_WRITE_BUFFER, GL30C.GL_RGBA32UI, first, end - first,
                    GL30C.GL_RGBA_INTEGER, GL11C.GL_UNSIGNED_INT, (ByteBuffer) null);
        }
        if (end < bytes) {
            GL43C.glClearBufferSubData(GL31C.GL_COPY_WRITE_BUFFER, GL30C.GL_R8UI, end, bytes - end,
                    GL30C.GL_RED_INTEGER, GL11C.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        }
    }

    static long floor16(long bytes) {
        return bytes & ~15L;
    }

    static int clearWidth(long bytes) {
        return (bytes & 15) == 0 ? 16 : (bytes & 3) == 0 ? 4 : 1;
    }
}
