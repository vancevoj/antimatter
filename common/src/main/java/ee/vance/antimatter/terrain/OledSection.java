package ee.vance.antimatter.terrain;

/** Duck interface on vanilla's RenderSection (mixin oled.RenderSectionOledMixin): OLED world bookkeeping, render thread. */
public interface OledSection {
    /** Last time (ms, Oled clock) the section was in view or in the predicted view. */
    long antimatter$oledSeen();

    void antimatter$oledSeen(long ms);

    /** Frame stamp: the section is in this frame's visible list. */
    int antimatter$oledVisible();

    void antimatter$oledVisible(int frame);

    /** Stamp of the last graph pass that found the section in the cave graph. */
    int antimatter$oledGraph();

    void antimatter$oledGraph(int pass);

    /** Its mesh memory was given back and no build has published since. */
    boolean antimatter$oledEvicted();

    void antimatter$oledEvicted(boolean evicted);

    /** Eviction generation: builds made before the last eviction carry an older one and their uploads are dropped. */
    int antimatter$oledGen();

    /** Cancels the section's live rebuild and resort tasks (vanilla's own cancelTasks). */
    void antimatter$oledCancel();
}
