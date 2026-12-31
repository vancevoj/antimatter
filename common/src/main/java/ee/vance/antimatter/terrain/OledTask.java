package ee.vance.antimatter.terrain;

/** Duck interface on vanilla's section rebuild task: the eviction generation of its section when it was made. */
public interface OledTask {
    int antimatter$oledGen();

    void antimatter$oledGen(int gen);
}
