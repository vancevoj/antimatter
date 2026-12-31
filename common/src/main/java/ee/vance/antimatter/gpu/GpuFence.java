package ee.vance.antimatter.gpu;

/**
 * A reusable fence. {@link CommandEncoder#signal} arms it after the commands recorded so far; checking it never
 * allocates, so a ring of fences costs nothing per frame. On renderpearl a fence signals when the frame's submission
 * that contains it completes (end of that frame's GPU work), never earlier than on GL.
 */
public interface GpuFence extends AutoCloseable {
    /** Armed and not yet reset. */
    boolean armed();

    /**
     * Non-blocking: true when signaled (or failed, or not armed). The first check after arming flushes the commands so
     * the fence is sure to arrive at the GPU (GL: GL_SYNC_FLUSH_COMMANDS_BIT; renderpearl submits at frame end anyway).
     */
    boolean poll();

    /**
     * Check a fence from an earlier submission without requesting another flush. As with {@link #poll()}, check
     * {@link #failed()} before reusing storage. If submission is uncertain, a later poll() can ensure progress.
     */
    default boolean pollSubmitted() {
        return poll();
    }

    /** Waits up to {@code timeoutNs}. See the ordering contract on {@link CommandEncoder} for fences of this frame. */
    boolean await(long timeoutNs);

    /** The driver reported a failed wait (treated as signaled). */
    boolean failed();

    /** Disarms and frees the backend object. The fence stays usable. */
    void reset();

    @Override
    void close();
}
