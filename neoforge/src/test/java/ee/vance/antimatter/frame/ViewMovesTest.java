package ee.vance.antimatter.frame;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** frame.lessGarbage: the restricted camera move moves the same sections, in the same order, to the same places as vanilla's. */
class ViewMovesTest {
    /** A grid of section origins that logs every move. */
    private static final class Table implements ViewMoves.Grid {
        final int gx, gy, gz;
        final int[] ox, oy, oz;
        final List<String> log = new ArrayList<>();

        Table(int gx, int gy, int gz, int minY) {
            this.gx = gx;
            this.gy = gy;
            this.gz = gz;
            int n = gx * gy * gz;
            ox = new int[n];
            oy = new int[n];
            oz = new int[n];
            // as createSections leaves them
            for (int x = 0; x < gx; x++) {
                for (int y = 0; y < gy; y++) {
                    for (int z = 0; z < gz; z++) {
                        int i = antimatter$index(x, y, z);
                        ox[i] = x * 16;
                        oy[i] = minY + y * 16;
                        oz[i] = z * 16;
                    }
                }
            }
        }

        @Override
        public int antimatter$index(int x, int y, int z) {
            return (z * gy + y) * gx + x;
        }

        @Override
        public void antimatter$place(int index, int x, int y, int z) {
            if (x != ox[index] || y != oy[index] || z != oz[index]) {
                ox[index] = x;
                oy[index] = y;
                oz[index] = z;
                log.add(index + ":" + x + "," + y + "," + z);
            }
        }

        /** Vanilla's ViewArea.repositionCamera on this table. */
        void vanilla(int i, int j, int minY) {
            for (int k = 0; k < gx; k++) {
                int l = gx * 16;
                int i1 = i - 8 - l / 2;
                int j1 = i1 + Math.floorMod(k * 16 - i1, l);
                for (int k1 = 0; k1 < gz; k1++) {
                    int l1 = gz * 16;
                    int i2 = j - 8 - l1 / 2;
                    int j2 = i2 + Math.floorMod(k1 * 16 - i2, l1);
                    for (int k2 = 0; k2 < gy; k2++) {
                        int l2 = minY + k2 * 16;
                        antimatter$place(antimatter$index(k, k2, k1), j1, l2, j2);
                    }
                }
            }
        }
    }

    @Test
    void sameMovesAsVanilla() {
        Random r = new Random(3);
        long moved = 0;
        for (int round = 0; round < 40; round++) {
            int rd = 2 + r.nextInt(14);
            int g = rd * 2 + 1;
            int gy = 4 + r.nextInt(21);
            int minY = -64 + 16 * r.nextInt(3);
            Table a = new Table(g, gy, g, minY);
            Table b = new Table(g, gy, g, minY);
            int i = r.nextInt(2000) - 1000;
            int j = r.nextInt(2000) - 1000;
            a.vanilla(i, j, minY);
            b.vanilla(i, j, minY);
            for (int step = 0; step < 300; step++) {
                int ni = i;
                int nj = j;
                switch (r.nextInt(5)) {
                    case 0 -> {
                    } // straight up or down: the same block column
                    case 1 -> ni += r.nextInt(33) - 16;
                    case 2 -> nj += r.nextInt(33) - 16;
                    case 3 -> {
                        ni += r.nextInt(400) - 200;
                        nj += r.nextInt(400) - 200;
                    }
                    default -> {
                        ni += r.nextInt(5) - 2;
                        nj += r.nextInt(5) - 2;
                    }
                }
                a.log.clear();
                b.log.clear();
                a.vanilla(ni, nj, minY);
                ViewMoves.move(b, g, gy, g, minY, i, j, ni, nj);
                assertEquals(a.log, b.log, "round " + round + " step " + step);
                moved += a.log.size();
                i = ni;
                j = nj;
            }
        }
        assertTrue(moved > 10_000, "moves tested: " + moved);
    }
}
