package ee.vance.antimatter.cull;

/** Added to a section rebuild task: when it was created (it reads the level after that point). */
public interface CullTask {
    long antimatter$seq();

    void antimatter$made(long seq);
}
