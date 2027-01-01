package ee.vance.antimatter.join;

/** One pass over the unload queue while stopping the server. Only the server thread touches this object. */
public final class UnloadPass {
    static final int LIMIT = 64;
    private int retries;
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    /** A repeated position with a completed future queues another attempt in this same pass. */
    public void scheduled(long position, boolean futureDone) {
        if (!seen.add(position) && futureDone && retries < LIMIT) retries++;
    }

    public boolean canPoll(boolean hasTime) {
        return hasTime && retries < LIMIT;
    }
}
