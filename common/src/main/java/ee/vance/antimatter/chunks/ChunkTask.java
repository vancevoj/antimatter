package ee.vance.antimatter.chunks;

/** A packet with a chunk in the game's line of things to do, see {@link ChunkPace}. */
public record ChunkTask(Runnable handle) implements Runnable {
    @Override
    public void run() {
        ChunkPace.taken();
        handle.run();
    }
}
