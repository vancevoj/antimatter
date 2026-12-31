package ee.vance.antimatter.mesher;

import net.minecraft.util.random.WeightedEntry;
import net.minecraft.util.random.WeightedRandom;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.SingleThreadedRandomSource;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The mesher replays WeightedBakedModel's draw once per block on its own single-threaded random. It must pick the same
 * model as vanilla's code on vanilla's random (RandomSource.create() is a LegacyRandomSource) for every seed.
 */
class WeightedPickTest {
    @Test
    void sameModelAsVanillaForEverySeed() {
        Random r = new Random(1234);
        SingleThreadedRandomSource ours = new SingleThreadedRandomSource(0L);
        for (int set = 0; set < 200; set++) {
            int n = 1 + r.nextInt(6);
            int[] weights = new int[n];
            List<WeightedEntry.Wrapper<Integer>> list = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                weights[i] = 1 + r.nextInt(r.nextBoolean() ? 3 : 50);
                list.add(WeightedEntry.wrap(i, weights[i]));
            }
            int total = WeightedRandom.getTotalWeight(list);
            for (int k = 0; k < 2000; k++) {
                long seed = r.nextLong();
                LegacyRandomSource vanilla = new LegacyRandomSource(42L);
                vanilla.setSeed(seed);
                int expected = WeightedRandom.getWeightedItem(list, Math.abs((int) vanilla.nextLong()) % total).map(WeightedEntry.Wrapper::data).orElse(-1);
                assertEquals(expected, StateInfo.pick(ours, seed, weights, total), "seed " + seed);
            }
        }
    }
}
