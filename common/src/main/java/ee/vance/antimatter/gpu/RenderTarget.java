package ee.vance.antimatter.gpu;

/**
 * Where a pass draws: a color attachment and an optional depth (or depth-stencil) attachment. On GL a framebuffer
 * object (or the window, or a vanilla target); on renderpearl the texture views a {@code RenderPassDescriptor} names.
 */
public interface RenderTarget extends AutoCloseable {
    int width();

    int height();

    /** Null for the window and for vanilla targets. */
    GpuTexture color();

    GpuTexture depth();

    /** Frees what this target owns (its framebuffer, and textures created for it by the caller stay theirs). */
    @Override
    void close();
}
