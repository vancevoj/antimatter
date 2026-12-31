package ee.vance.antimatter.gpu;

/**
 * A compute shader with named uniform and storage slots (declaration order). Only when {@link GpuCaps#compute}:
 * renderpearl 26.4 has no compute stage, so every compute path needs a draw or CPU fallback.
 */
public interface ComputePipeline extends AutoCloseable {
    @Override
    void close();
}
