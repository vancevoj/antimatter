package ee.vance.antimatter.capes;

/** A player whose cape has been seen up close keeps how it hangs (null: nobody looked yet). It goes with the player: a new body starts with a cape at rest. */
public interface CapeWearer {
    CapeMotion antimatter$cape();

    void antimatter$cape(CapeMotion motion);
}
