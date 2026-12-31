package ee.vance.antimatter.gpu;

/**
 * GPU timestamp slots (renderpearl {@code GpuQueryPool}). Written with {@link CommandEncoder#writeTimestamp} or
 * {@link RenderPass#writeTimestamp}, read a few frames later.
 */
public interface TimerPool extends AutoCloseable {
    int size();

    /** True when the slot's value can be read without waiting. */
    boolean available(int index);

    /**
     * True when the entire nonempty range can be read without waiting. Its current timestamps must have been
     * issued in increasing slot order. A backend with ordered results can check the last slot alone.
     */
    default boolean availableRange(int first, int count) {
        for (int i = first + count - 1; i >= first; i--) {
            if (!available(i)) {
                return false;
            }
        }
        return true;
    }

    /**
     * The timestamp in ns (ticks times {@link GpuCaps#timestampPeriodNs}). Call after {@link #available}: GL would
     * block until the value arrives, renderpearl returns -1.
     */
    long valueNs(int index);

    @Override
    void close();
}
