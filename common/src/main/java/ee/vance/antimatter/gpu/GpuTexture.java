package ee.vance.antimatter.gpu;

/** A 2D texture. Usage flags match renderpearl's {@code GpuTexture} values. */
public interface GpuTexture extends AutoCloseable {
    int USAGE_COPY_DST = 1;
    int USAGE_COPY_SRC = 2;
    int USAGE_TEXTURE_BINDING = 4;
    int USAGE_RENDER_ATTACHMENT = 8;

    GpuFormat format();

    int width();

    int height();

    @Override
    void close();
}
