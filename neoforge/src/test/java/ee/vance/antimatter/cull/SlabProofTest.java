package ee.vance.antimatter.cull;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Whenever the layer proof says "hidden", every sampled sight line from the eye to the box must pass through a solid
 * voxel (exact voxel walk). Random voxel worlds with walls, noise and holes; thousands of eye and box pairs.
 */
class SlabProofTest {
    private static final int N = 40;

    @Test
    void hiddenMeansEverySightLineHitsSolid() {
        Random r = new Random(1215);
        SlabProof proof = new SlabProof();
        int hidden = 0;
        int cases = 0;
        for (int world = 0; world < 60; world++) {
            boolean[][][] solid = new boolean[N][N][N];
            double density = 0.05 + r.nextDouble() * 0.5;
            for (int x = 0; x < N; x++) {
                for (int y = 0; y < N; y++) {
                    for (int z = 0; z < N; z++) {
                        solid[x][y][z] = r.nextDouble() < density;
                    }
                }
            }
            // a few walls with holes
            for (int w = 0; w < 4; w++) {
                int axis = r.nextInt(3);
                int at = 5 + r.nextInt(N - 10);
                for (int a = 0; a < N; a++) {
                    for (int b = 0; b < N; b++) {
                        boolean hole = r.nextDouble() < 0.02;
                        int[] c = new int[3];
                        c[axis] = at;
                        c[(axis + 1) % 3] = a;
                        c[(axis + 2) % 3] = b;
                        solid[c[0]][c[1]][c[2]] = !hole;
                    }
                }
            }
            SlabProof.Blocks blocks = new SlabProof.Blocks() {
                @Override
                public boolean solidAndDrawn(int x, int y, int z) {
                    return in(x, y, z) && solid[x][y][z];
                }

                @Override
                public boolean solid(int x, int y, int z) {
                    return in(x, y, z) && solid[x][y][z];
                }
            };
            for (int t = 0; t < 400; t++) {
                double ex = 2 + r.nextDouble() * (N - 4);
                double ey = 2 + r.nextDouble() * (N - 4);
                double ez = 2 + r.nextDouble() * (N - 4);
                if (solid[(int) ex][(int) ey][(int) ez]) {
                    continue;
                }
                double sx = 0.3 + r.nextDouble() * 2.5;
                double sy = 0.3 + r.nextDouble() * 2.5;
                double sz = 0.3 + r.nextDouble() * 2.5;
                double bx = 2 + r.nextDouble() * (N - 4 - sx);
                double by = 2 + r.nextDouble() * (N - 4 - sy);
                double bz = 2 + r.nextDouble() * (N - 4 - sz);
                if (ex > bx - 0.01 && ex < bx + sx + 0.01 && ey > by - 0.01 && ey < by + sy + 0.01 && ez > bz - 0.01 && ez < bz + sz + 0.01) {
                    continue;
                }
                cases++;
                if (!proof.hidden(ex, ey, ez, bx, by, bz, bx + sx, by + sy, bz + sz, blocks)) {
                    continue;
                }
                hidden++;
                int k = 8;
                for (int i = 0; i <= k; i++) {
                    for (int j = 0; j <= k; j++) {
                        for (int l = 0; l <= k; l++) {
                            double px = bx + sx * i / k;
                            double py = by + sy * j / k;
                            double pz = bz + sz * l / k;
                            if (!hitsSolid(solid, ex, ey, ez, px, py, pz)) {
                                fail("proof said hidden, but a sight line reaches the box: eye " + ex + "," + ey + "," + ez + " point " + px + "," + py + "," + pz);
                            }
                        }
                    }
                }
            }
        }
        assertTrue(hidden > 100, "too few hidden cases to mean anything: " + hidden + " of " + cases);
        timing(proof, r);
        System.out.println("SLABPROOF hidden " + hidden + " of " + cases + " cases, every sampled sight line blocked");
    }

    /** A layer to try first (the one that proved a box hidden before, or any other) never changes the answer. */
    @Test
    void hintNeverChangesTheAnswer() {
        Random r = new Random(4242);
        SlabProof proof = new SlabProof();
        int hinted = 0;
        int cases = 0;
        for (int world = 0; world < 40; world++) {
            boolean[][][] solid = new boolean[N][N][N];
            double density = 0.05 + r.nextDouble() * 0.6;
            for (int x = 0; x < N; x++) {
                for (int y = 0; y < N; y++) {
                    for (int z = 0; z < N; z++) {
                        solid[x][y][z] = r.nextDouble() < density;
                    }
                }
            }
            SlabProof.Blocks blocks = new SlabProof.Blocks() {
                @Override
                public boolean solidAndDrawn(int x, int y, int z) {
                    return in(x, y, z) && solid[x][y][z];
                }

                @Override
                public boolean solid(int x, int y, int z) {
                    return in(x, y, z) && solid[x][y][z];
                }
            };
            int lastAxis = -1;
            int lastLayer = 0;
            for (int t = 0; t < 600; t++) {
                double ex = 2 + r.nextDouble() * (N - 4);
                double ey = 2 + r.nextDouble() * (N - 4);
                double ez = 2 + r.nextDouble() * (N - 4);
                double bx = 2 + r.nextDouble() * (N - 7);
                double by = 2 + r.nextDouble() * (N - 7);
                double bz = 2 + r.nextDouble() * (N - 7);
                double sx = 0.3 + r.nextDouble() * 2.5;
                double sy = 0.3 + r.nextDouble() * 2.5;
                double sz = 0.3 + r.nextDouble() * 2.5;
                proof.hintAxis = -1;
                boolean plain = proof.hidden(ex, ey, ez, bx, by, bz, bx + sx, by + sy, bz + sz, blocks);
                int wonA = proof.wonAxis;
                int wonL = proof.wonLayer;
                // the last win (a moving eye), a random layer, and this pair's own win as the hint
                int[][] hints = {{SlabProof.MIDDLE, 0}, {lastAxis, lastLayer}, {r.nextInt(4) - 1, r.nextInt(N)}, {wonA, wonL}};
                for (int[] h : hints) {
                    proof.hintAxis = h[0];
                    proof.hintLayer = h[1];
                    boolean withHint = proof.hidden(ex, ey, ez, bx, by, bz, bx + sx, by + sy, bz + sz, blocks);
                    proof.hintAxis = -1;
                    cases++;
                    if (withHint != plain) {
                        fail("hint " + h[0] + "/" + h[1] + " changed the answer: " + plain + " to " + withHint);
                    }
                    if (withHint && proof.wonAxis == h[0] && proof.wonLayer == h[1]) {
                        hinted++;
                    }
                }
                if (plain && wonA >= 0) {
                    lastAxis = wonA;
                    lastLayer = wonL;
                }
            }
        }
        assertTrue(hinted > 1000, "hints rarely used: " + hinted + " of " + cases);
    }

    /** Cost per proof attempt in an open world (nothing hides anything: the worst case, every layer tried and failed) and a walled one. */
    private static void timing(SlabProof proof, Random r) {
        for (String kind : new String[]{"open", "walled"}) {
            boolean[][][] solid = new boolean[N][N][N];
            if (kind.equals("walled")) {
                for (int a = 0; a < N; a++) {
                    for (int b = 0; b < N; b++) {
                        solid[20][a][b] = true;
                    }
                }
            }
            SlabProof.Blocks blocks = new SlabProof.Blocks() {
                @Override
                public boolean solidAndDrawn(int x, int y, int z) {
                    return in(x, y, z) && solid[x][y][z];
                }

                @Override
                public boolean solid(int x, int y, int z) {
                    return in(x, y, z) && solid[x][y][z];
                }
            };
            int calls = 0;
            int yes = 0;
            long best = Long.MAX_VALUE;
            for (int round = 0; round < 20; round++) {
                long t0 = System.nanoTime();
                for (int t = 0; t < 2000; t++) {
                    double ex = 2 + (t % 7);
                    double bx = 30 + (t % 5) * 0.3;
                    if (proof.hidden(ex, 10.5 + (t % 3), 12.2, bx, 9, 11, bx + 0.9, 10.4, 11.9, blocks)) {
                        yes++;
                    }
                    calls++;
                }
                best = Math.min(best, System.nanoTime() - t0);
            }
            System.out.printf(java.util.Locale.ROOT, "SLABPROOF cost %s: %.0f ns per attempt (best of 20 rounds of 2000), hidden %d of %d%n",
                    kind, best / 2000.0, yes, calls);
        }
    }

    private static boolean in(int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < N && y < N && z < N;
    }

    /** Fine march along the segment (step 1/64 block): does it enter a solid voxel before reaching the point? */
    private static boolean hitsSolid(boolean[][][] solid, double ax, double ay, double az, double bx, double by, double bz) {
        double len = Math.sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay) + (bz - az) * (bz - az));
        int steps = (int) Math.ceil(len * 64);
        for (int s = 1; s < steps; s++) {
            double t = (double) s / steps;
            int x = (int) Math.floor(ax + (bx - ax) * t);
            int y = (int) Math.floor(ay + (by - ay) * t);
            int z = (int) Math.floor(az + (bz - az) * t);
            if (in(x, y, z) && solid[x][y][z]) {
                return true;
            }
        }
        return false;
    }
}
