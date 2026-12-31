package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.vertex.VertexSorting;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/** ExactSort must give vanilla's permutation bit for bit, ties included. */
class ExactSortTest {
    @Test
    void sameOrderAsVanilla() {
        Random r = new Random(20261215L);
        for (int round = 0; round < 400; round++) {
            int n = r.nextInt(3000);
            Vector3f[] c = new Vector3f[n];
            for (int i = 0; i < n; i++) {
                // block-grid centroids (many exact ties) mixed with arbitrary floats
                if (r.nextInt(3) == 0) {
                    c[i] = new Vector3f(r.nextFloat() * 16, r.nextFloat() * 16, r.nextFloat() * 16);
                } else {
                    c[i] = new Vector3f(r.nextInt(33) * 0.5f, r.nextInt(33) * 0.5f, r.nextInt(33) * 0.5f);
                }
            }
            float x = r.nextInt(5) == 0 ? 8f : (r.nextFloat() - 0.5f) * 400;
            float y = r.nextInt(5) == 0 ? 8f : (r.nextFloat() - 0.5f) * 400;
            float z = r.nextInt(5) == 0 ? 8f : (r.nextFloat() - 0.5f) * 400;
            int[] vanilla = VertexSorting.byDistance(x, y, z).sort(c);
            int[] ours = new ExactSort(x, y, z).sort(c);
            assertArrayEquals(vanilla, ours, "round " + round + " n " + n);
        }
    }

    /** Not a gate: prints the speed of both sorts on water-like sections (run with AM_SORT_BENCH=1 in the environment). */
    @Test
    void speed() {
        if (System.getenv("AM_SORT_BENCH") == null) {
            return;
        }
        Random r = new Random(1);
        int[] sizes = {64, 256, 1024, 4096};
        for (int n : sizes) {
            Vector3f[] c = new Vector3f[n];
            for (int i = 0; i < n; i++) {
                c[i] = new Vector3f(r.nextInt(16) + 0.5f, 14.888f, r.nextInt(16) + 0.5f);
            }
            long sink = 0;
            for (int w = 0; w < 3; w++) {
                long t0 = System.nanoTime();
                for (int k = 0; k < 2000; k++) {
                    sink += VertexSorting.byDistance(3.2f, 20.1f, -7.7f).sort(c)[0];
                }
                long t1 = System.nanoTime();
                for (int k = 0; k < 2000; k++) {
                    sink += new ExactSort(3.2f, 20.1f, -7.7f).sort(c)[0];
                }
                long t2 = System.nanoTime();
                if (w == 2) {
                    System.out.printf("sort n=%d: vanilla %.1f us, exact %.1f us (%d)%n", n, (t1 - t0) / 2000e3, (t2 - t1) / 2000e3, sink & 1);
                }
            }
        }
    }
}
