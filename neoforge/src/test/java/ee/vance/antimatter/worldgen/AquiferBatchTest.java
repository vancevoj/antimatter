package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Feature;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** The aquifer route counts its blocks in batches: same answers, the shared counter moves once per batch. */
class AquiferBatchTest {
    /** A stand-in noise aquifer: answers null (solid) for positive substance and "air" (null state here) otherwise. */
    static final class Stub implements Aquifer, AquiferFast.Fast {
        int fast;
        int real;

        @Override
        public BlockState antimatter$compute(DensityFunction.FunctionContext context, double substance) {
            fast++;
            return null;
        }

        @Override
        public BlockState computeSubstance(DensityFunction.FunctionContext context, double substance) {
            real++;
            return null;
        }

        @Override
        public boolean shouldScheduleFluidUpdate() {
            return false;
        }
    }

    @Test
    void countsInBatchesWithTheSameAnswers() throws ReflectiveOperationException {
        // the foreign mixin check needs a running Mixin service; a unit test has none (and no foreign mixins)
        var checked = AquiferFast.class.getDeclaredField("checked");
        checked.setAccessible(true);
        checked.setBoolean(null, true);
        boolean was = Feature.WORLDGEN_AQUIFER.on();
        Feature.WORLDGEN_AQUIFER.labSet(true);
        try {
            Stub stub = new Stub();
            AquiferFast.Route route = new AquiferFast.Route(stub);
            DensityFunction.FunctionContext at = new DensityFunction.SinglePointContext(0, 0, 0);
            long before = AquiferFast.CALLS.sum();
            int n = AquiferFast.BATCH * 2 + 17;
            for (int i = 0; i < n; i++) {
                assertSame(null, route.computeSubstance(at, -1.0));
            }
            assertEquals(0, stub.real);
            assertEquals(n, stub.fast);
            assertEquals(2L * AquiferFast.BATCH, AquiferFast.CALLS.sum() - before);
        } finally {
            Feature.WORLDGEN_AQUIFER.labSet(was);
        }
    }
}
