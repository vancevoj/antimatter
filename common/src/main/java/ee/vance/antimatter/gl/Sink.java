package ee.vance.antimatter.gl;

/** On the game's vertex builder: takes finished vertices as numbers. */
public interface Sink {
    void am$put(int[] vertices, int ints);
    /** What the builder adds to every position. */
    double am$x();
    double am$y();
    double am$z();
}
