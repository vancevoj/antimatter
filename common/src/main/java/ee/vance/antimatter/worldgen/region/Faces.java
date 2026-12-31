package ee.vance.antimatter.worldgen.region;

import net.minecraft.core.AxisCycle;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;

import java.util.BitSet;

/**
 * The outer faces of a grid of blocks (a tree, a building: DiscreteVoxelShape.forAllFaces) in the game's order. Rows along
 * the grid's own direction jump from edge to edge, the others step through the bits directly.
 */
public final class Faces {
    private static final AxisCycle[] TURNS = {AxisCycle.NONE, AxisCycle.FORWARD, AxisCycle.BACKWARD};

    private Faces() {
    }

    public static void each(DiscreteVoxelShape shape, BitSet full, DiscreteVoxelShape.IntFaceConsumer to) {
        int ySize = shape.getYSize(), zSize = shape.getZSize();
        for (AxisCycle turn : TURNS) {
            AxisCycle back = turn.inverse();
            Direction.Axis along = back.cycle(Direction.Axis.Z);
            int as = shape.getSize(back.cycle(Direction.Axis.X)), bs = shape.getSize(back.cycle(Direction.Axis.Y)), cs = shape.getSize(along);
            Direction before = Direction.fromAxisAndDirection(along, Direction.AxisDirection.NEGATIVE), behind = Direction.fromAxisAndDirection(along, Direction.AxisDirection.POSITIVE);
            int a = step(back, 1, 0, 0, ySize, zSize), b = step(back, 0, 1, 0, ySize, zSize), c = step(back, 0, 0, 1, ySize, zSize);
            for (int i = 0; i < as; i++) {
                for (int j = 0; j < bs; j++) {
                    int row = i * a + j * b;
                    if (c == 1) {
                        for (int s = full.nextSetBit(row), end = row + cs; s >= 0 && s < end; ) {
                            int e = Math.min(full.nextClearBit(s), end);
                            face(to, before, back, i, j, s - row);
                            face(to, behind, back, i, j, e - row - 1);
                            s = e < end ? full.nextSetBit(e) : -1;
                        }
                        continue;
                    }
                    boolean was = false;
                    for (int k = 0; k <= cs; k++) {
                        boolean is = k != cs && full.get(row + k * c);
                        if (is != was) {
                            if (is) face(to, before, back, i, j, k);
                            else face(to, behind, back, i, j, k - 1);
                            was = is;
                        }
                    }
                }
            }
        }
    }

    private static int step(AxisCycle back, int a, int b, int c, int ySize, int zSize) {
        return (back.cycle(a, b, c, Direction.Axis.X) * ySize + back.cycle(a, b, c, Direction.Axis.Y)) * zSize + back.cycle(a, b, c, Direction.Axis.Z);
    }

    private static void face(DiscreteVoxelShape.IntFaceConsumer to, Direction side, AxisCycle back, int a, int b, int c) {
        to.consume(side, back.cycle(a, b, c, Direction.Axis.X), back.cycle(a, b, c, Direction.Axis.Y), back.cycle(a, b, c, Direction.Axis.Z));
    }
}
