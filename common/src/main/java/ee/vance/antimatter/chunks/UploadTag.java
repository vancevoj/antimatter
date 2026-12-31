package ee.vance.antimatter.chunks;

/** Added to vanilla's section compile task: was it caused by the player (an edit), so its upload must not wait. */
public interface UploadTag {
    boolean antimatter$player();

    void antimatter$markPlayer();

    boolean antimatter$highPriority();
}
