package ee.vance.antimatter.gpu;

/**
 * Draws into one render target, like renderpearl's {@code RenderPass}. All state comes from the pipeline and the
 * calls below; nothing is inherited from before the pass, nothing leaks after {@link #end()}.
 *
 * <p>Slots are the pipeline's uniform declaration order ({@link PipelineDesc#uniformBuffer},
 * {@link PipelineDesc#sampler}); renderpearl binds the same names.
 */
public interface RenderPass {
    void setPipeline(Pipeline pipeline);

    /** Vertex data for the pipeline's layout, starting at {@code offset} bytes. */
    void setVertexBuffer(GpuBuffer buffer, long offset);

    void setIndexBuffer(GpuBuffer buffer, IndexType type);

    void setUniformBuffer(int slot, GpuBuffer buffer, long offset, long size);

    void setTexture(int slot, GpuTexture texture, Sampler sampler);

    /** A buffer read as texels in the shader ({@link PipelineDesc#texelBuffer}). */
    void setTexelBuffer(int slot, GpuBuffer buffer, PipelineDesc.TexelFormat format);

    void setViewport(int x, int y, int w, int h);

    void setScissor(int x, int y, int w, int h);

    void clearScissor();

    void draw(int firstVertex, int vertexCount);

    void drawIndexed(int indexCount, int firstIndex, int baseVertex);

    /** Many indexed draws in one call. Needs {@link GpuCaps#multiDrawSeparate}, else use indirect draws. */
    void multiDrawIndexed(MultiDraw draws);

    /**
     * Indexed draws whose parameters live in a buffer (USAGE_INDIRECT), {@code stride} bytes apart, in the
     * DrawElementsIndirectCommand / VkDrawIndexedIndirectCommand layout (count, instances, first index, base vertex,
     * base instance). {@code count > 1} needs {@link GpuCaps#multiDrawIndirect}.
     */
    void drawIndexedIndirect(GpuBuffer commands, long offset, int count, int stride);

    void writeTimestamp(TimerPool pool, int index);

    /** Ends the pass and puts back everything the host renderer expects. */
    void end();

    /** Counts the samples of the draws until {@link #endQuery} into {@code query} (GL only). One query open at a time. */
    void beginQuery(OcclusionQuery query);

    void endQuery();

    enum IndexType {
        U16(2),
        U32(4);

        public final int bytes;

        IndexType(int bytes) {
            this.bytes = bytes;
        }
    }

    enum Sampler {
        NEAREST_CLAMP,
        LINEAR_CLAMP,
        NEAREST_REPEAT,
        LINEAR_REPEAT,
        /** As its owner has set it, for pictures borrowed from the game. */
        OWNERS
    }
}
