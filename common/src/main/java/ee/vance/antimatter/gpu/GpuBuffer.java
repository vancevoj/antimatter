package ee.vance.antimatter.gpu;

import java.nio.ByteBuffer;

/** A GPU buffer. Usage flags match renderpearl's {@code GpuBuffer} values (STORAGE is Antimatter's, GL only). */
public interface GpuBuffer extends AutoCloseable {
    int USAGE_MAP_READ = 1;
    int USAGE_MAP_WRITE = 2;
    int USAGE_HINT_CLIENT_STORAGE = 4;
    int USAGE_COPY_DST = 8;
    int USAGE_COPY_SRC = 16;
    int USAGE_VERTEX = 32;
    int USAGE_INDEX = 64;
    int USAGE_UNIFORM = 128;
    int USAGE_INDIRECT = 512;
    /** Shader storage (compute). No renderpearl equivalent in 26.4. */
    int USAGE_STORAGE = 1024;
    /** Stay mapped while the GPU uses it. Needs {@link GpuCaps#persistentMapping}; the caller syncs with fences. */
    int USAGE_PERSISTENT = 2048;

    long size();

    int usage();

    /** The persistent mapping (USAGE_PERSISTENT with MAP_READ or MAP_WRITE), else null. Never reallocated. */
    ByteBuffer mapped();

    /**
     * Maps the whole buffer. Read maps return what the GPU wrote; call only after a fence signaled for the writes
     * (on GL the driver would also wait, on renderpearl it would not). Unmap before the GPU uses the buffer again.
     */
    ByteBuffer map(boolean read, boolean write);

    void unmap();

    @Override
    void close();
}
