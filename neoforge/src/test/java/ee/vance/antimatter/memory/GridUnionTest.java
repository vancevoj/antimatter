package ee.vance.antimatter.memory;

import ee.vance.antimatter.memory.GridUnion.Axis;
import ee.vance.antimatter.memory.GridUnion.Bounds;
import ee.vance.antimatter.memory.GridUnion.Grid;
import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GridUnionTest {
    @Test
    void includesLastBitOfAFullWidthRowAndPreservesEmptySentinels() {
        var line = new Axis(1, null, null);
        var z = new Axis(64, null, null);
        var empty = new Grid(1, 1, 64, new BitSet());
        var last = new Grid(1, 1, 64, new BitSet());
        last.bits().set(63);
        var target = new BitSet();
        assertEquals(new Bounds(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE,
                Integer.MIN_VALUE + 1, Integer.MIN_VALUE + 1, Integer.MIN_VALUE + 1),
                GridUnion.union(target, empty, empty, line, line, z));
        assertEquals(new Bounds(0, 0, 63, 1, 1, 64), GridUnion.union(target, empty, last, line, line, z));
        assertEquals(last.bits(), target);
    }

    @Test
    void allPairsOfTwoByTwoByTwoGridsHaveTheExpectedBitsAndBounds() {
        var pair = new Axis(2, null, null);
        Grid[] inputs = new Grid[256];
        Bounds[] bounds = new Bounds[256];
        for (int bits = 0; bits < 256; bits++) {
            inputs[bits] = new Grid(2, 2, 2, BitSet.valueOf(new long[]{bits}));
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE;
            int x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
            for (int cell = 0; cell < 8; cell++) {
                if ((bits & (1 << cell)) != 0) {
                    int x = cell >> 2, y = (cell >> 1) & 1, z = cell & 1;
                    x0 = Math.min(x0, x);
                    x1 = Math.max(x1, x);
                    y0 = Math.min(y0, y);
                    y1 = Math.max(y1, y);
                    z0 = Math.min(z0, z);
                    z1 = Math.max(z1, z);
                }
            }
            bounds[bits] = new Bounds(x0, y0, z0, x1 + 1, y1 + 1, z1 + 1);
        }
        for (int i = 0; i < 256; i++) {
            for (int j = 0; j < 256; j++) {
                var target = new BitSet();
                assertEquals(bounds[i | j], GridUnion.union(target, inputs[i], inputs[j], pair, pair, pair));
                assertEquals(inputs[i | j].bits(), target);
            }
        }
    }

    @Test
    void largestSupportedGridReachesTheLastCell() {
        var axis = new Axis(64, null, null);
        var input = new Grid(64, 64, 64, new BitSet());
        input.bits().set(64 * 64 * 64 - 1);
        var target = new BitSet();
        assertEquals(new Bounds(63, 63, 63, 64, 64, 64),
                GridUnion.union(target, input, input, axis, axis, axis));
        assertEquals(input.bits(), target);
    }

    @Test
    void matchesCellByCellForUnequalShapesOverlappingRowsAndMissingIndices() {
        Random r = new Random(4781);
        for (int run = 0; run < 2000; run++) {
            Grid a = grid(r), b = grid(r);
            BitSet oldA = (BitSet) a.bits().clone(), oldB = (BitSet) b.bits().clone();
            Axis x = mapping(r, 13), y = mapping(r, 11), z = mapping(r, 64);
            BitSet expected = new BitSet(), actual = new BitSet();
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE;
            int x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
            for (int i = 0; i < x.n(); i++) {
                for (int j = 0; j < y.n(); j++) {
                    for (int k = 0; k < z.n(); k++) {
                        if (full(a, x.a(i), y.a(j), z.a(k)) || full(b, x.b(i), y.b(j), z.b(k))) {
                            expected.set((i * y.n() + j) * z.n() + k);
                            x0 = Math.min(x0, i);
                            y0 = Math.min(y0, j);
                            z0 = Math.min(z0, k);
                            x1 = Math.max(x1, i);
                            y1 = Math.max(y1, j);
                            z1 = Math.max(z1, k);
                        }
                    }
                }
            }
            assertEquals(new Bounds(x0, y0, z0, x1 + 1, y1 + 1, z1 + 1), GridUnion.union(actual, a, b, x, y, z));
            assertEquals(expected, actual);
            assertEquals(oldA, a.bits());
            assertEquals(oldB, b.bits());
        }
    }

    private static Grid grid(Random r) {
        int x = r.nextInt(12), y = r.nextInt(13), z = r.nextInt(49);
        var bits = new BitSet();
        for (int i = 0; i < x * y * z; i++) {
            if (r.nextBoolean()) {
                bits.set(i);
            }
        }
        return new Grid(x, y, z, bits);
    }

    private static Axis mapping(Random r, int max) {
        int n = 1 + r.nextInt(max);
        if (r.nextInt(4) == 0) {
            return new Axis(n, null, null);
        }
        int[] a = new int[n], b = new int[n];
        for (int i = 0; i < n; i++) {
            a[i] = r.nextInt(max + 3) - 1;
            b[i] = r.nextInt(max + 3) - 1;
        }
        return new Axis(n, a, b);
    }

    private static boolean full(Grid grid, int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < grid.x() && y < grid.y() && z < grid.z()
                && grid.bits().get((x * grid.y() + y) * grid.z() + z);
    }
}
