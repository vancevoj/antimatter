package ee.vance.antimatter.join;

/** Server thread only. A single shutdown pass can request one extra chunk task poll for its own level. */
public interface UnloadProgress {
    boolean antimatter$takeYield();
}
