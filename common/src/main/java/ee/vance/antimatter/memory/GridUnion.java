package ee.vance.antimatter.memory;

import java.util.BitSet;

/** Build vanilla grid unions one row at a time during startup. Every call constructs its own result. */
public final class GridUnion {
    private GridUnion() {
    }

    public interface Access {
        BitSet antimatter$unionBits();
        void antimatter$setUnionBounds(int x0, int y0, int z0, int x1, int y1, int z1);
    }
}
