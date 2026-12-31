package ee.vance.antimatter.gpu;

import java.nio.ByteBuffer;

/**
 * Records GPU work in order, like renderpearl's {@code CommandEncoder}. On GL every call executes immediately in the
 * game's context; on renderpearl the calls are recorded into the frame's submission.
 *
 * <p>Ordering contract (holds on both): commands run in the order they are recorded. A fence signals once everything
 * recorded before it has finished. On renderpearl that is at the end of the frame's submission, so a fence of the
 * current frame must not be waited on with a timeout unless {@link GpuCaps#midFrameWait}; polling is always fine.
 */
public interface CommandEncoder {
    int CLEAR_NONE = 0;
    int CLEAR_COLOR = 1;
    int CLEAR_DEPTH = 2;
    int CLEAR_STENCIL = 4;

    int ASPECT_COLOR = 1;
    int ASPECT_DEPTH = 2;
    int ASPECT_STENCIL = 4;

    /** A pass over the whole target that keeps its contents. */
    RenderPass beginPass(RenderTarget target);

    /**
     * A pass limited to the render area (x, y, w, h; GL lower-left origin, matching texture rows on both backends),
     * clearing the attachments named in {@code clear} first. One pass open at a time; it reuses one object, so it never
     * allocates.
     */
    RenderPass beginPass(RenderTarget target, int x, int y, int w, int h, int clear, float r, float g, float b, float a,
                         float depth);

    /**
     * 1:1 copy of a rectangle between two targets of compatible formats, nearest, no scaling. {@code aspects}:
     * ASPECT_* flags. GL: glBlitFramebuffer; renderpearl: copyTextureToTexture per aspect. Scaled or filtered copies
     * need a draw pass.
     */
    void copy(RenderTarget src, RenderTarget dst, int x, int y, int w, int h, int aspects);

    /** As {@link #copy}, with different source and destination positions (renderpearl copyTextureToTexture). */
    void copy(RenderTarget src, int srcX, int srcY, RenderTarget dst, int dstX, int dstY, int w, int h, int aspects);

    /** Full-width opaque terrain cache. Copy color and depth together. */
    default void copySurface(RenderTarget src, RenderTarget dst, int rows) {
        copySurface(src, dst, rows, ASPECT_COLOR | ASPECT_DEPTH);
    }

    /** Transfer only the attachments needed by the next reader. */
    default void copySurface(RenderTarget src, RenderTarget dst, int rows, int aspects) {
        copy(src, dst, 0, 0, src.width(), rows, aspects);
    }

    /** Buffer to buffer copy (GL: glCopyBufferSubData; renderpearl: copyToBuffer). */
    void copyBuffer(GpuBuffer src, long srcOffset, GpuBuffer dst, long dstOffset, long size);

    /** Uploads pixels into a rectangle of a texture, tightly packed in the texture's format (renderpearl writeToTexture). */
    void writeTexture(GpuTexture dst, ByteBuffer data, int x, int y, int w, int h);

    /** Color pixels (RGBA8) of a target into a buffer with USAGE_MAP_READ; map it after a fence. */
    void readPixels(RenderTarget src, int x, int y, int w, int h, GpuBuffer dst, long offset);

    /** Uploads bytes into a buffer (GL: glBufferSubData; renderpearl: writeToBuffer). */
    void writeBuffer(GpuBuffer dst, long offset, ByteBuffer data);

    /** Arms (or re-arms) a fence after everything recorded so far. */
    void signal(GpuFence fence);

    /** GPU timestamp into a pool slot when the commands before it have run. */
    void writeTimestamp(TimerPool pool, int index);

    /** Compute: binds a pipeline. Only when {@link GpuCaps#compute}. */
    void bindCompute(ComputePipeline pipeline);

    /** Compute: a storage buffer for the bound compute pipeline's slot. */
    void setStorageBuffer(int slot, GpuBuffer buffer, long offset, long size);

    /** Compute: a uniform buffer for the bound compute pipeline's slot. */
    void setComputeUniformBuffer(int slot, GpuBuffer buffer, long offset, long size);

    void dispatch(int x, int y, int z);

    /** Compute: makes storage writes visible to later draws (indirect commands, vertex data, uniforms). */
    void computeBarrier();

    /**
     * Blocks until the GPU has finished everything. GL: glFinish. renderpearl has no device-idle call; the
     * port waits for a fence of the previous submission instead (frame boundary only).
     */
    void finish();

    /**
     * GL only: until {@link #endConditional}, draws and clears (passes, and any GL draw made meanwhile, vanilla's too)
     * run only when {@code query} counted samples, or only when it counted none ({@code inverted},
     * {@link GpuDevice#invertedConditional}). The GPU waits for the count; the CPU does not. Copies
     * ({@link #copy}, glBlitFramebuffer) are not reliably covered on every driver: copy with a draw inside.
     */
    void beginConditional(OcclusionQuery query, boolean inverted);

    void endConditional();
}
