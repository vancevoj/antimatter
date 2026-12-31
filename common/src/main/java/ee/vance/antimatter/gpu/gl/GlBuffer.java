package ee.vance.antimatter.gpu.gl;

import ee.vance.antimatter.gpu.GpuBuffer;
import ee.vance.antimatter.gpu.GpuException;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL44C;

import java.nio.ByteBuffer;

/**
 * GL buffer. Created, filled and mapped through GL_COPY_WRITE_BUFFER, a binding point vanilla never uses, so no
 * vanilla-visible binding changes. Persistent buffers use immutable storage (GL 4.4), coherent, mapped once.
 */
final class GlBuffer implements GpuBuffer {
    private static final int SCRATCH = GL31C.GL_COPY_WRITE_BUFFER;
    final int id;
    private final long size;
    private final int usage;
    private ByteBuffer persistent;
    private boolean mapped;
    /** Buffer texture views, one per texel format, made on first use. */
    private int[] texelViews;

    private GlBuffer(int id, long size, int usage) {
        this.id = id;
        this.size = size;
        this.usage = usage;
    }

    static GlBuffer create(int usage, long size, ByteBuffer data, boolean persistentCap) {
        int id = GL15C.glGenBuffers();
        GL15C.glBindBuffer(SCRATCH, id);
        boolean persistent = (usage & USAGE_PERSISTENT) != 0;
        if (persistent) {
            if (!persistentCap) {
                GL15C.glBindBuffer(SCRATCH, 0);
                GL15C.glDeleteBuffers(id);
                throw new GpuException("persistent mapping is not supported here");
            }
            int flags = GL44C.GL_MAP_PERSISTENT_BIT | GL44C.GL_MAP_COHERENT_BIT;
            if ((usage & USAGE_MAP_READ) != 0) {
                flags |= GL30C.GL_MAP_READ_BIT;
            }
            if ((usage & USAGE_MAP_WRITE) != 0) {
                flags |= GL30C.GL_MAP_WRITE_BIT;
            }
            if ((usage & USAGE_HINT_CLIENT_STORAGE) != 0) {
                flags |= GL44C.GL_CLIENT_STORAGE_BIT;
            }
            if (data != null) {
                GL44C.glBufferStorage(SCRATCH, data, flags | GL44C.GL_DYNAMIC_STORAGE_BIT);
            } else {
                GL44C.glBufferStorage(SCRATCH, size, flags | GL44C.GL_DYNAMIC_STORAGE_BIT);
            }
        } else {
            int hint = (usage & USAGE_MAP_READ) != 0 ? GL15C.GL_STREAM_READ
                    : (usage & USAGE_MAP_WRITE) != 0 ? GL15C.GL_STREAM_DRAW : GL15C.GL_STATIC_DRAW;
            if (data != null) {
                GL15C.glBufferData(SCRATCH, data, hint);
            } else {
                GL15C.glBufferData(SCRATCH, size, hint);
            }
        }
        GlBuffer b = new GlBuffer(id, data != null ? data.remaining() : size, usage);
        if (persistent && (usage & (USAGE_MAP_READ | USAGE_MAP_WRITE)) != 0) {
            int access = GL44C.GL_MAP_PERSISTENT_BIT | GL44C.GL_MAP_COHERENT_BIT
                    | ((usage & USAGE_MAP_READ) != 0 ? GL30C.GL_MAP_READ_BIT : 0)
                    | ((usage & USAGE_MAP_WRITE) != 0 ? GL30C.GL_MAP_WRITE_BIT : 0);
            b.persistent = GL30C.glMapBufferRange(SCRATCH, 0, b.size, access);
        }
        GL15C.glBindBuffer(SCRATCH, 0);
        return b;
    }

    @Override
    public long size() {
        return size;
    }

    @Override
    public int usage() {
        return usage;
    }

    @Override
    public ByteBuffer mapped() {
        return persistent;
    }

    @Override
    public ByteBuffer map(boolean read, boolean write) {
        if (persistent != null) {
            return persistent;
        }
        GL15C.glBindBuffer(SCRATCH, id);
        int access = (read ? GL30C.GL_MAP_READ_BIT : 0) | (write ? GL30C.GL_MAP_WRITE_BIT : 0);
        ByteBuffer b = GL30C.glMapBufferRange(SCRATCH, 0, size, access);
        GL15C.glBindBuffer(SCRATCH, 0);
        mapped = b != null;
        return b;
    }

    @Override
    public void unmap() {
        if (mapped) {
            GL15C.glBindBuffer(SCRATCH, id);
            GL15C.glUnmapBuffer(SCRATCH);
            GL15C.glBindBuffer(SCRATCH, 0);
            mapped = false;
        }
    }

    int texelView(ee.vance.antimatter.gpu.PipelineDesc.TexelFormat format) {
        if (texelViews == null) {
            texelViews = new int[ee.vance.antimatter.gpu.PipelineDesc.TexelFormat.values().length];
        }
        int t = texelViews[format.ordinal()];
        if (t == 0) {
            t = texelViews[format.ordinal()] = org.lwjgl.opengl.GL11C.glGenTextures();
            org.lwjgl.opengl.GL11C.glBindTexture(GL31C.GL_TEXTURE_BUFFER, t);
            int internal = switch (format) {
                case RGBA32F -> GL30C.GL_RGBA32F;
                case RG32UI -> GL30C.GL_RG32UI;
                case R32UI -> GL30C.GL_R32UI;
                case RGBA8 -> org.lwjgl.opengl.GL11C.GL_RGBA8;
            };
            GL31C.glTexBuffer(GL31C.GL_TEXTURE_BUFFER, internal, id);
        }
        return t;
    }

    void write(long offset, ByteBuffer data) {
        GL15C.glBindBuffer(SCRATCH, id);
        GL15C.glBufferSubData(SCRATCH, offset, data);
        GL15C.glBindBuffer(SCRATCH, 0);
    }

    @Override
    public void close() {
        if (texelViews != null) {
            for (int t : texelViews) {
                if (t != 0) {
                    org.lwjgl.opengl.GL11C.glDeleteTextures(t);
                }
            }
        }
        if (persistent != null) {
            GL15C.glBindBuffer(SCRATCH, id);
            GL15C.glUnmapBuffer(SCRATCH);
            GL15C.glBindBuffer(SCRATCH, 0);
            persistent = null;
        }
        GL15C.glDeleteBuffers(id);
    }
}
