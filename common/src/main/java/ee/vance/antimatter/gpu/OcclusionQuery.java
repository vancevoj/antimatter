package ee.vance.antimatter.gpu;

/**
 * Samples that passed between {@link RenderPass#beginQuery} and {@link RenderPass#endQuery} (GL occlusion query,
 * {@code GL_SAMPLES_PASSED}). GL only ({@link GpuCaps#occlusionQueries}); renderpearl has none, so a feature built on it
 * needs another path on 26.x. Its main use is {@link CommandEncoder#beginConditional}: the GPU decides from the count
 * without the CPU waiting.
 */
public interface OcclusionQuery extends AutoCloseable {
    /** The count when the GPU has it, else -1 (never waits). */
    long poll();

    /** Waits for the count. */
    long await();

    @Override
    void close();
}
