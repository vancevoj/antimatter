package ee.vance.antimatter.boot;

import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

class ShapeMemoTest {
    @Test
    void collisionsRequireOrderedIdenticalInputs() {
        ShapeMemo.Table table = new ShapeMemo.Table(1);
        VoxelShape a = Shapes.box(0, 0, 0, 0.5, 0.5, 0.5);
        VoxelShape b = Shapes.block();
        BooleanOp op = BooleanOp.ONLY_SECOND;
        table.put(a, b, op, true);
        assertEquals(true, table.get(a, b, op));
        assertNull(table.get(b, a, op));
        assertNull(table.get(a, b, BooleanOp.ONLY_FIRST));
        assertNull(table.get(Shapes.box(0, 0, 0, 0.5, 0.5, 0.5), b, op));
        table.put(b, a, op, false);
        assertEquals(false, table.get(b, a, op));
        assertNull(table.get(a, b, op));
    }

    @Test
    void concurrentEvictionKeepsEachAnswerAttachedToItsInputs() throws Exception {
        ShapeMemo.Table table = new ShapeMemo.Table(8);
        var shapes = new VoxelShape[]{Shapes.block(), Shapes.empty(), Shapes.box(0, 0, 0, 1, 0.5, 1),
                Shapes.box(0, 0, 0.1, 1, 0.875, 1), Shapes.box(0.5, 0, 0, 0.75, 0.3, 0.9)};
        var ops = new BooleanOp[]{BooleanOp.ONLY_SECOND, BooleanOp.NOT_SAME, BooleanOp.AND};
        try (var threads = Executors.newFixedThreadPool(4)) {
            var jobs = new ArrayList<Future<Integer>>();
            for (int i = 0; i < 4; i++) {
                int seed = i;
                jobs.add(threads.submit(() -> {
                    Random random = new Random(seed);
                    int hits = 0;
                    for (int n = 0; n < 20000; n++) {
                        var a = shapes[random.nextInt(shapes.length)];
                        var b = shapes[random.nextInt(shapes.length)];
                        var op = ops[random.nextInt(ops.length)];
                        boolean answer = Shapes.joinIsNotEmpty(a, b, op);
                        Boolean hit = table.get(a, b, op);
                        if (hit != null) {
                            assertEquals(answer, hit);
                            hits++;
                        } else {
                            table.put(a, b, op, answer);
                        }
                    }
                    return hits;
                }));
            }
            for (var job : jobs) {
                assertTrue(job.get() > 0);
            }
        }
    }
}
