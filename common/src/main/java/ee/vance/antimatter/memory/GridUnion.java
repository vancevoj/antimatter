package ee.vance.antimatter.memory;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.gridunion.IndirectMergerAccess;
import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CubePointRange;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import net.minecraft.world.phys.shapes.IdenticalMerger;
import net.minecraft.world.phys.shapes.IndirectMerger;

import java.util.BitSet;
import java.util.concurrent.atomic.LongAdder;

/** Build vanilla grid unions one row at a time during startup. Every call constructs its own result. */
public final class GridUnion {
    private static volatile boolean active;
    private static final LongAdder joins = new LongAdder();

    private GridUnion() {
    }

    static {
        start();
    }

    private static void start() {
        if (!Feature.BOOT_GRID_UNION.on()) {
            return;
        }
        try {
            String hit = ForeignPatches.on("net.minecraft.world.phys.shapes.DiscreteVoxelShape", "net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape",
                    "net.minecraft.world.phys.shapes.IdenticalMerger", "net.minecraft.world.phys.shapes.IndirectMerger", "net.minecraft.world.phys.shapes.CubePointRange");
            if (hit != null) {
                Guard.disable(Feature.BOOT_GRID_UNION, "another mod changes the grid operation: " + hit);
                return;
            }
            LoadWindow.onLoadingClosed(GridUnion::finish);
            active = true;
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_GRID_UNION, t);
        }
    }

    private static void finish() {
        if (active) {
            active = false;
            Log.info("Grid union: " + joins.sum() + " row-based joins");
        }
    }

    public interface Access {
        BitSet antimatter$unionBits();
        void antimatter$setUnionBounds(int x0, int y0, int z0, int x1, int y1, int z1);
    }

    public static BitSetDiscreteVoxelShape join(DiscreteVoxelShape a, DiscreteVoxelShape b,
                                                Object x, Object y, Object z, BooleanOp op) {
        if (!active || op != BooleanOp.OR || !Feature.BOOT_GRID_UNION.on()
                || a.getClass() != BitSetDiscreteVoxelShape.class || b.getClass() != BitSetDiscreteVoxelShape.class) {
            return null;
        }
        try {
            Axis mx = axis(x), my = axis(y), mz = axis(z);
            if (mx == null || my == null || mz == null) {
                return null;
            }
            BitSetDiscreteVoxelShape result = new BitSetDiscreteVoxelShape(mx.n, my.n, mz.n);
            Access access = (Access) (Object) result;
            Bounds bounds = union(access.antimatter$unionBits(), Grid.of(a), Grid.of(b), mx, my, mz);
            access.antimatter$setUnionBounds(bounds.x0, bounds.y0, bounds.z0, bounds.x1, bounds.y1, bounds.z1);
            joins.increment();
            return result;
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_GRID_UNION, t);
            return null;
        }
    }

    record Grid(int x, int y, int z, BitSet bits) {
        static Grid of(DiscreteVoxelShape g) {
            return new Grid(g.getXSize(), g.getYSize(), g.getZSize(), ((Access) g).antimatter$unionBits());
        }

        int row(int i, int j) {
            return i >= 0 && i < x && j >= 0 && j < y ? (i * y + j) * z : -1;
        }
    }

    record Axis(int n, int[] first, int[] second) {
        int a(int i) {
            return first == null ? i : first[i];
        }

        int b(int i) {
            return second == null ? i : second[i];
        }
    }

    private static Axis axis(Object merger) {
        if (merger.getClass() == IdenticalMerger.class) {
            IdenticalMerger m = (IdenticalMerger) merger;
            Class<?> coords = m.getList().getClass();
            if (coords != DoubleArrayList.class && coords != CubePointRange.class) {
                return null;
            }
            int n = m.size() - 1;
            return n > 0 && n <= 64 ? new Axis(n, null, null) : null;
        }
        if (merger.getClass() == IndirectMerger.class) {
            int n = ((IndirectMerger) merger).size() - 1;
            IndirectMergerAccess m = (IndirectMergerAccess) merger;
            return n > 0 && n <= 64 ? new Axis(n, m.antimatter$first(), m.antimatter$second()) : null;
        }
        return null;
    }

    record Bounds(int x0, int y0, int z0, int x1, int y1, int z1) {}

    /** Each mask bit represents one Z cell. Use the original join's sentinel bounds for an empty result. */
    static Bounds union(BitSet target, Grid a, Grid b, Axis x, Axis y, Axis z) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 0; i < x.n; i++) {
            int ax = x.a(i), bx = x.b(i);
            for (int j = 0; j < y.n; j++) {
                int ao = a.row(ax, y.a(j)), bo = b.row(bx, y.b(j));
                if (ao < 0 && bo < 0) {
                    continue;
                }
                long mask = 0;
                for (int k = 0; k < z.n; k++) {
                    int az = z.a(k), bz = z.b(k);
                    if ((ao >= 0 && az >= 0 && az < a.z && a.bits.get(ao + az))
                            || (bo >= 0 && bz >= 0 && bz < b.z && b.bits.get(bo + bz))) {
                        mask |= 1L << k;
                    }
                }
                if (mask == 0) {
                    continue;
                }
                minX = Math.min(i, minX);
                maxX = i;
                minY = Math.min(j, minY);
                maxY = Math.max(j, maxY);
                minZ = Math.min(Long.numberOfTrailingZeros(mask), minZ);
                maxZ = Math.max(63 - Long.numberOfLeadingZeros(mask), maxZ);
                int offset = (i * y.n + j) * z.n;
                do {
                    target.set(offset + Long.numberOfTrailingZeros(mask));
                    mask &= mask - 1;
                } while (mask != 0);
            }
        }
        return new Bounds(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1);
    }
}
