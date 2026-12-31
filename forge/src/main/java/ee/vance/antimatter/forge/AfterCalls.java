package ee.vance.antimatter.forge;

import com.mojang.blaze3d.vertex.VertexSorting;
import ee.vance.antimatter.fx.RadixSort;

/** Where Forge's older patch library cannot reach (static methods of interfaces), the plugin sends the result through here. */
public final class AfterCalls {
    private AfterCalls() {
    }

    /** Every distance sorting gets the linear-time sort in front of the game's. */
    public static VertexSorting sorting(VertexSorting made, VertexSorting.DistanceFunction by) {
        return made == null || by == null ? made : RadixSort.wrap(by, made);
    }
}
