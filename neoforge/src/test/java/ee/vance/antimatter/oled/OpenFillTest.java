package ee.vance.antimatter.oled;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Whenever the fill says "sealed", every sight line from any point of the camera's block, in any direction, meets a
 * wall before it leaves the world, and every block it passes before that is in the open set (exact voxel walk).
 * Random voxel worlds: closed rooms of random size with random wall gaps, caves of noise, walls with holes.
 */
class OpenFillTest {
    private static final int N = 48;

    @Test
    void sealedMeansEverySightLineEndsOnAWallInsideTheSet() {
        Random r = new Random(20261216L);
        OpenFill fill = new OpenFill();
        BlockBits open = new BlockBits();
        int sealed = 0;
        int escapes = 0;
        long rays = 0;
        for (int world = 0; world < 400; world++) {
            boolean[][][] solid = new boolean[N][N][N];
            int kind = world % 3;
            if (kind == 0) {
                // noise caves
                double density = 0.35 + r.nextDouble() * 0.4;
                for (int x = 0; x < N; x++) {
                    for (int y = 0; y < N; y++) {
                        for (int z = 0; z < N; z++) {
                            solid[x][y][z] = r.nextDouble() < density;
                        }
                    }
                }
            } else {
                // a hollow box room, sometimes with a few gaps in its walls, plus noise outside
                for (int x = 0; x < N; x++) {
                    for (int y = 0; y < N; y++) {
                        for (int z = 0; z < N; z++) {
                            solid[x][y][z] = r.nextDouble() < 0.1;
                        }
                    }
                }
                int x0 = 2 + r.nextInt(10);
                int y0 = 2 + r.nextInt(10);
                int z0 = 2 + r.nextInt(10);
                int x1 = x0 + 3 + r.nextInt(N - x0 - 6);
                int y1 = y0 + 3 + r.nextInt(N - y0 - 6);
                int z1 = z0 + 3 + r.nextInt(N - z0 - 6);
                for (int x = x0; x <= x1; x++) {
                    for (int y = y0; y <= y1; y++) {
                        for (int z = z0; z <= z1; z++) {
                            boolean wall = x == x0 || x == x1 || y == y0 || y == y1 || z == z0 || z == z1;
                            solid[x][y][z] = wall || (kind == 2 && r.nextDouble() < 0.05);
                        }
                    }
                }
                int gaps = kind == 2 ? r.nextInt(3) : 0;
                for (int g = 0; g < gaps; g++) {
                    int axis = r.nextInt(3);
                    int[] c = {x0 + 1 + r.nextInt(x1 - x0 - 1), y0 + 1 + r.nextInt(y1 - y0 - 1), z0 + 1 + r.nextInt(z1 - z0 - 1)};
                    c[axis] = r.nextBoolean() ? (axis == 0 ? x0 : axis == 1 ? y0 : z0) : (axis == 0 ? x1 : axis == 1 ? y1 : z1);
                    solid[c[0]][c[1]][c[2]] = false;
                }
                solid[(x0 + x1) / 2][(y0 + y1) / 2][(z0 + z1) / 2] = false;
            }
            OpenFill.World w = (x, y, z) -> x < 0 || y < 0 || z < 0 || x >= N || y >= N || z >= N ? OpenFill.World.ESCAPE
                    : solid[x][y][z] ? OpenFill.World.WALL : OpenFill.World.OPEN;
            for (int t = 0; t < 6; t++) {
                int cx;
                int cy;
                int cz;
                do {
                    cx = 1 + r.nextInt(N - 2);
                    cy = 1 + r.nextInt(N - 2);
                    cz = 1 + r.nextInt(N - 2);
                } while (solid[cx][cy][cz]);
                int res = fill.run(w, cx, cy, cz, open, 1_000_000, 1000);
                if (res == OpenFill.ESCAPES) {
                    escapes++;
                    continue;
                }
                assertEquals(OpenFill.SEALED, res);
                sealed++;
                for (int k = 0; k < 600; k++) {
                    rays++;
                    double ox = cx + r.nextDouble();
                    double oy = cy + r.nextDouble();
                    double oz = cz + r.nextDouble();
                    double dx = r.nextGaussian();
                    double dy = r.nextGaussian();
                    double dz = r.nextGaussian();
                    walk(solid, open, ox, oy, oz, dx, dy, dz);
                }
            }
        }
        assertTrue(sealed > 200, "too few sealed cases: " + sealed);
        assertTrue(escapes > 50, "too few open cases: " + escapes);
        System.out.println("OpenFillTest: " + sealed + " sealed fills, " + escapes + " open, " + rays + " sight lines walked");
    }

    @Test
    void costOfARoom() {
        // a room of 31 x 19 x 31 open blocks inside one-block walls
        OpenFill fill = new OpenFill();
        BlockBits open = new BlockBits();
        OpenFill.World w = (x, y, z) -> x > 0 && x < 32 && y > 0 && y < 20 && z > 0 && z < 32 ? OpenFill.World.OPEN : OpenFill.World.WALL;
        long best = Long.MAX_VALUE;
        for (int i = 0; i < 200; i++) {
            long t = System.nanoTime();
            assertEquals(OpenFill.SEALED, fill.run(w, 16, 10, 16, open, 100_000, 1000));
            best = Math.min(best, System.nanoTime() - t);
        }
        assertEquals(31 * 19 * 31, open.size());
        System.out.println("OpenFillTest: a 31x19x31 room (" + open.size() + " open blocks) fills in " + best / 1000 + " us (best of 200)");
    }

    @Test
    void untrustedBlockGivesUp() {
        OpenFill fill = new OpenFill();
        BlockBits open = new BlockBits();
        // a closed 5x5x5 room with one wall block in an untrusted mesh
        OpenFill.World w = (x, y, z) -> {
            boolean inside = x > 0 && x < 4 && y > 0 && y < 4 && z > 0 && z < 4;
            if (x == 4 && y == 2 && z == 2) {
                return OpenFill.World.UNKNOWN;
            }
            return inside ? OpenFill.World.OPEN : OpenFill.World.WALL;
        };
        assertEquals(OpenFill.GAVE_UP, fill.run(w, 2, 2, 2, open, 1000, 100));
        OpenFill.World w2 = (x, y, z) -> x > 0 && x < 4 && y > 0 && y < 4 && z > 0 && z < 4 ? OpenFill.World.OPEN : OpenFill.World.WALL;
        assertEquals(OpenFill.SEALED, fill.run(w2, 2, 2, 2, open, 1000, 100));
        assertEquals(27, open.size());
    }

    /** Exact voxel walk (Amanatides and Woo): until a solid voxel, every voxel entered must be open and inside. */
    private static void walk(boolean[][][] solid, BlockBits open, double ox, double oy, double oz, double dx, double dy, double dz) {
        int x = (int) Math.floor(ox);
        int y = (int) Math.floor(oy);
        int z = (int) Math.floor(oz);
        int sx = dx > 0 ? 1 : -1;
        int sy = dy > 0 ? 1 : -1;
        int sz = dz > 0 ? 1 : -1;
        double tdx = Math.abs(1.0 / dx);
        double tdy = Math.abs(1.0 / dy);
        double tdz = Math.abs(1.0 / dz);
        double tx = (dx > 0 ? (x + 1 - ox) : (ox - x)) * tdx;
        double ty = (dy > 0 ? (y + 1 - oy) : (oy - y)) * tdy;
        double tz = (dz > 0 ? (z + 1 - oz) : (oz - z)) * tdz;
        for (int step = 0; step < 4 * N; step++) {
            if (tx < ty && tx < tz) {
                x += sx;
                tx += tdx;
            } else if (ty < tz) {
                y += sy;
                ty += tdy;
            } else {
                z += sz;
                tz += tdz;
            }
            if (x < 0 || y < 0 || z < 0 || x >= N || y >= N || z >= N) {
                fail("a sight line left the world from a sealed fill");
            }
            if (solid[x][y][z]) {
                return;
            }
            if (!open.contains(x, y, z)) {
                fail("a sight line entered a block outside the open set at " + x + " " + y + " " + z);
            }
        }
        fail("walk too long");
    }
}
