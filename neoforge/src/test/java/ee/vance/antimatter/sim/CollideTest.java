package ee.vance.antimatter.sim;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The closed-form full block collision must match vanilla's VoxelShape arithmetic bit for bit. */
class CollideTest {
    @Test
    void cubeMatchesVanillaBitForBit() {
        SplittableRandom r = new SplittableRandom(1234);
        double[] snaps = {0.0, 1e-7, -1e-7, 5e-8, -5e-8, 1e-9, 0.5, 1.0, -1.0};
        long checked = 0;
        for (int n = 0; n < 400_000; n++) {
            int x = r.nextInt(-3, 4), y = r.nextInt(-70, -60), z = r.nextInt(-3, 4);
            VoxelShape moved = Shapes.block().move(x, y, z);
            double minX = x + r.nextDouble(-2.5, 2.5), minY = y + r.nextDouble(-2.5, 2.5), minZ = z + r.nextDouble(-2.5, 2.5);
            if (r.nextInt(4) == 0) {
                // land exactly on or next to a face
                minX = x + Math.round(r.nextDouble(-2, 2)) + snaps[r.nextInt(snaps.length)];
                minY = y + Math.round(r.nextDouble(-2, 2)) + snaps[r.nextInt(snaps.length)];
                minZ = z + Math.round(r.nextDouble(-2, 2)) + snaps[r.nextInt(snaps.length)];
            }
            double w = r.nextInt(3) == 0 ? 0.6 : r.nextDouble(0.1, 2.0), h = r.nextDouble(0.1, 2.5);
            AABB box = new AABB(minX, minY, minZ, minX + w, minY + h, minZ + w);
            double off = r.nextInt(5) == 0 ? snaps[r.nextInt(snaps.length)] * (r.nextBoolean() ? 1 : -1) : r.nextDouble(-3, 3);
            for (Direction.Axis axis : Direction.Axis.values()) {
                double want = moved.collide(axis, box, off);
                double got = Collide.cube(axis, new double[]{box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ}, x, y, z, off);
                assertEquals(Double.doubleToRawLongBits(want), Double.doubleToRawLongBits(got),
                        () -> axis + " box " + box + " cube " + x + "," + y + "," + z + " off " + off + " want " + want + " got " + got);
                checked++;
            }
        }
        System.out.println("CollideTest: " + checked + " cases bit-identical");
    }
}
