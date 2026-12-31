package ee.vance.antimatter.memory;

import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import net.minecraft.world.phys.shapes.SliceShape;
import net.minecraft.world.phys.shapes.SubShape;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The six sides of block shapes, one object for equal ones (while loading, see {@link LoadWindow}). A wall has 324 states whose
 * shapes are equal in all but a few cases, and each state had sides of its own. Equal: the same cut through the same voxel grid
 * (those are shared already, {@link ShapeIntern}) with the same coordinates, bit for bit.
 */
public final class FaceIntern {
    private record Side(DiscreteVoxelShape grid, int x0, int y0, int z0, int x1, int y1, int z1, long[] at) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Side s && s.grid == grid && s.x0 == x0 && s.y0 == y0 && s.z0 == z0 && s.x1 == x1 && s.y1 == y1 && s.z1 == z1 && Arrays.equals(s.at, at);
        }

        @Override
        public int hashCode() {
            return ((System.identityHashCode(grid) * 31 + x0 * 7 + y0 * 11 + z0 * 13 + x1 * 17 + y1 * 19 + z1 * 23) * 31) ^ Arrays.hashCode(at);
        }
    }

    private record Six(VoxelShape[] sides) {
        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Six s) || s.sides.length != sides.length) return false;
            for (int i = 0; i < sides.length; i++) if (s.sides[i] != sides[i]) return false;
            return true;
        }

        @Override
        public int hashCode() {
            int h = 0;
            for (VoxelShape s : sides) h = h * 31 + System.identityHashCode(s);
            return h;
        }
    }

    private static volatile ConcurrentHashMap<Side, VoxelShape> sides = new ConcurrentHashMap<>(1 << 10);
    private static volatile ConcurrentHashMap<Six, VoxelShape[]> sixes = new ConcurrentHashMap<>(1 << 10);

    static {
        LoadWindow.onLoadingClosed(() -> {
            sides = null;
            sixes = null;
        });
    }

    private FaceIntern() {
    }

    public static VoxelShape side(VoxelShape face) {
        ConcurrentHashMap<Side, VoxelShape> m = sides;
        if (m == null || face.getClass() != SliceShape.class || !(face.shape instanceof SubShape s)) return face;
        DoubleList x = face.getCoords(Direction.Axis.X), y = face.getCoords(Direction.Axis.Y), z = face.getCoords(Direction.Axis.Z);
        long[] at = new long[x.size() + y.size() + z.size() + 2];
        int n = 0;
        for (DoubleList l : new DoubleList[]{x, y, z}) {
            for (int i = 0; i < l.size(); i++) at[n++] = Double.doubleToRawLongBits(l.getDouble(i));
            if (n < at.length) at[n++] = -1;
        }
        VoxelShape had = m.putIfAbsent(new Side(s.parent, s.startX, s.startY, s.startZ, s.endX, s.endY, s.endZ, at), face);
        if (had == null) return face;
        return had;
    }

    public static VoxelShape[] six(VoxelShape[] faces) {
        ConcurrentHashMap<Six, VoxelShape[]> m = sixes;
        if (m == null || faces == null) return faces;
        VoxelShape[] had = m.putIfAbsent(new Six(faces), faces);
        return had == null ? faces : had;
    }
}
