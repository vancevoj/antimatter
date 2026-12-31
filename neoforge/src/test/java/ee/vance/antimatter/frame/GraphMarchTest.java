package ee.vance.antimatter.frame;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** frame.lessGarbage: the occlusion graph's sight march on doubles answers exactly as vanilla's march on vectors. */
class GraphMarchTest {
    private static final double DIAGONAL = Math.ceil(Math.sqrt(3.0) * 16.0);

    /** Vanilla's loop from SectionOcclusionGraph.runUpdates, verbatim but for the cell lookup. */
    private static boolean vanilla(Vec3 cameraPosition, Vec3 start, int minY, int maxY, GraphMarch.Cells cells) {
        Vec3 vec31 = start;
        Vec3 vec3 = cameraPosition.subtract(vec31).normalize().scale(DIAGONAL);
        boolean flag2 = true;
        while (cameraPosition.subtract(vec31).lengthSqr() > 3600.0) {
            vec31 = vec31.add(vec3);
            if (vec31.y > (double) maxY || vec31.y < (double) minY) {
                break;
            }
            BlockPos p = BlockPos.containing(vec31.x, vec31.y, vec31.z);
            if (!cells.reached(p.getX(), p.getY(), p.getZ())) {
                flag2 = false;
                break;
            }
        }
        return flag2;
    }

    @Test
    void sameVerdictAsVanilla() {
        Random r = new Random(77);
        int no = 0;
        int yes = 0;
        for (int w = 0; w < 200; w++) {
            long salt = r.nextLong();
            int holes = 1 + r.nextInt(60); // one section in this many is missing from the walk
            GraphMarch.Cells cells = (x, y, z) -> {
                long h = ((long) (x >> 4) * 73856093L) ^ ((long) (y >> 4) * 19349663L) ^ ((long) (z >> 4) * 83492791L) ^ salt;
                return Math.floorMod(h, holes) != 0;
            };
            for (int t = 0; t < 500; t++) {
                Vec3 cam = new Vec3(r.nextDouble() * 400 - 200, -64 + r.nextDouble() * 384, r.nextDouble() * 400 - 200);
                // a neighbour's near corner: block coordinates on section edges, up to 200 blocks away
                Vec3 start = new Vec3(16 * Math.floorDiv((int) (cam.x + r.nextInt(400) - 200), 16), 16 * Math.floorDiv((int) (cam.y + r.nextInt(200) - 100), 16),
                        16 * Math.floorDiv((int) (cam.z + r.nextInt(400) - 200), 16));
                if (r.nextInt(50) == 0) {
                    start = cam; // the degenerate start
                }
                boolean ref = vanilla(cam, start, -64, 320, cells);
                boolean ours = GraphMarch.sees(cam.x, cam.y, cam.z, start.x, start.y, start.z, -64, 320, cells);
                assertEquals(ref, ours, "camera " + cam + " start " + start);
                if (ref) {
                    yes++;
                } else {
                    no++;
                }
            }
        }
        assertTrue(yes > 1000 && no > 1000, "both verdicts tested: " + yes + " / " + no);
    }
}
