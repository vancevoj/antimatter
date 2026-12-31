package ee.vance.antimatter.boot.stage;

import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class SupportFacesTest {
    private static boolean[] tests(int mask) {
        boolean[] out = new boolean[18];
        for (int i = 0; i < out.length; i++) out[i] = (mask & (1 << i)) != 0;
        return out;
    }

    @Test
    void laterModChangesCannotLeakIntoAnotherState() {
        SupportFaces table = new SupportFaces(1);
        boolean[] source = tests(0x2edc6);
        table.save(Shapes.block(), source);
        Arrays.fill(source, false);
        boolean[] next = tests(6);
        assertTrue(table.copyRemaining(Shapes.block(), next));
        assertArrayEquals(tests(0x2edc6), next);
        Arrays.fill(next, false);
        boolean[] third = tests(6);
        assertTrue(table.copyRemaining(Shapes.block(), third));
        assertArrayEquals(tests(0x2edc6), third);
    }

    @Test
    void mismatchOrCollisionLeavesIncomingTestsAlone() {
        SupportFaces table = new SupportFaces(1);
        VoxelShape half = Shapes.box(0, 0, 0, 1, 0.5, 1);
        assertTrue(SupportFaces.stock(half));
        assertFalse(SupportFaces.stock(null));
        table.save(half, tests(0x1fffe));
        boolean[] first = tests(7);
        assertFalse(table.copyRemaining(half, first));
        assertArrayEquals(tests(7), first);
        assertFalse(table.copyRemaining(half, new boolean[17]));
        assertFalse(table.copyRemaining(Shapes.box(0, 0, 0, 1, 0.5, 1), tests(6)));
        table.save(Shapes.empty(), tests(6));
        assertFalse(table.copyRemaining(half, tests(6)));
        assertThrows(IllegalArgumentException.class, () -> new SupportFaces(3));
    }

    @Test
    void racingWritersNeverSplitShapeAndTests() throws Exception {
        SupportFaces table = new SupportFaces(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> check(table, Shapes.block(), 0x3ffff));
            var two = pool.submit(() -> check(table, Shapes.empty(), 7));
            one.get();
            two.get();
        }
    }

    private static void check(SupportFaces table, VoxelShape shape, int mask) {
        boolean[] source = tests(mask);
        for (int i = 0; i < 10000; i++) {
            table.save(shape, source);
            boolean[] dest = tests(7);
            if (table.copyRemaining(shape, dest)) assertArrayEquals(source, dest);
        }
    }

    @Test
    void failedOrNestedRebuildDoesNotRetryWorldCallbacks() {
        int[] calls = {0};
        ShapeOnce.rebuild(() -> {
            calls[0]++;
            assertThrows(IllegalStateException.class, () -> ShapeOnce.rebuild(() -> {
                calls[0]++;
                throw new IllegalStateException();
            }));
        });
        assertEquals(2, calls[0]);
    }
}
