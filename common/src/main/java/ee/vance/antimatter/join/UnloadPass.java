package ee.vance.antimatter.join;

/** One pass over the unload queue while stopping the server. Only the server thread touches this object. */
public final class UnloadPass {
    static final int LIMIT = 64;
    private int retries;

    /** A completed save future immediately queues another attempt when generation still owns the chunk. */
    public void scheduled(int generationReferences, boolean futureDone) {
        if (generationReferences > 0 && futureDone && retries < LIMIT) retries++;
    }

    public boolean canPoll(boolean hasTime) {
        return hasTime && retries < LIMIT;
    }
}
