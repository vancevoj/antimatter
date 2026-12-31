package ee.vance.antimatter.capes;

/** What was read of a player for one frame, with the cape as it hangs (null: the game's own is drawn) and how far away it is. */
public interface CapeDrawn {
    CapeMotion antimatter$cape();

    double antimatter$away();

    void antimatter$cape(CapeMotion motion, double awaySquared);
}
