package ee.vance.antimatter.lane;

import net.minecraft.client.renderer.state.GameRenderState;

/** Classes that keep a state object of the frame: those that read into it and those that draw from it. */
public final class LaneHolders {
    private LaneHolders() {
    }

    public interface Draw {
        void antimatter$drawFrom(GameRenderState s);
    }

    public interface Read {
        void antimatter$readInto(GameRenderState s);
    }
}
