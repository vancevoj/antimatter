package rip.antimatter.worldgen;

import com.mojang.math.OctahedralGroup;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The game's table of turned directions is complete before several threads make structures ({@link ParallelSteps#ready}). */
class TurnedDirectionsTest {
    @Test
    void completeForEverybody() {
        ParallelSteps.ready();
        AtomicInteger missing = new AtomicInteger();
        IntStream.range(0, 64).parallel().forEach(i -> {
            for (OctahedralGroup g : OctahedralGroup.values()) for (Direction d : Direction.values()) if (g.rotate(d) == null) missing.incrementAndGet();
        });
        assertEquals(0, missing.get());
    }
}
