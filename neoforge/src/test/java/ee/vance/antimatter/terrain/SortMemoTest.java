package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.vertex.VertexSorting;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Both skip criteria must only ever claim vanilla's own permutation. */
class SortMemoTest {
    /** Water-like, glass-like and arbitrary translucent sections. */
    private static Vector3f[] section(Random r, int kind) {
        int n = switch (kind) {
            case 0 -> 1 + r.nextInt(256); // water surface
            case 1 -> 1 + r.nextInt(40); // a few glass faces
            default -> r.nextInt(1500);
        };
        Vector3f[] c = new Vector3f[n];
        for (int i = 0; i < n; i++) {
            c[i] = switch (kind) {
                case 0 -> new Vector3f(r.nextInt(16) + 0.5f, 14.888f, r.nextInt(16) + 0.5f);
                case 1 -> r.nextBoolean() ? new Vector3f(r.nextInt(16) + 0.5f, r.nextInt(16) + 0.5f, r.nextInt(17))
                        : new Vector3f(r.nextInt(17), r.nextInt(16) + 0.5f, r.nextInt(16) + 0.5f);
                default -> r.nextInt(3) == 0 ? new Vector3f(r.nextFloat() * 16, r.nextFloat() * 16, r.nextFloat() * 16)
                        : new Vector3f(r.nextInt(33) * 0.5f, r.nextInt(33) * 0.5f, r.nextInt(33) * 0.5f);
            };
        }
        return c;
    }

    private static float cam(Random r, float span) {
        return r.nextInt(8) == 0 ? 8f : (r.nextFloat() - 0.5f) * span;
    }

    /** Every camera inside the proven radius sorts to the remembered order, also just inside its edge. */
    @Test
    void radiusIsExact() {
        Random r = new Random(20261215L);
        int memos = 0, nonZero = 0, probes = 0;
        for (int round = 0; round < 3000; round++) {
            Vector3f[] c = section(r, round % 3);
            float span = round % 2 == 0 ? 64 : 600;
            float x = cam(r, span), y = cam(r, span), z = cam(r, span);
            int[] order = VertexSorting.byDistance(x, y, z).sort(c);
            SortMemo m = SortMemo.of(c, order, x, y, z);
            memos++;
            if (m.r2 <= 0 && m.wx < 0) {
                continue;
            }
            nonZero++;
            // probe scale: the ball radius, or the largest per-axis reach of the weighted form
            double rad = Math.max(Math.sqrt(m.r2), m.wx < 0 ? 0 : Math.min(SortMemo.R_MAX, 1 / Math.max(1e-9, Math.min(m.wx, Math.min(m.wy, m.wz)))));
            for (int p = 0; p < 40; p++) {
                double dx = r.nextGaussian(), dy = r.nextGaussian(), dz = r.nextGaussian();
                double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                // half the probes sit at 0.999 to 1 of the radius, along axes too
                double f = p % 2 == 0 ? 0.999 + 0.001 * r.nextDouble() : r.nextDouble();
                if (p % 8 == 1) {
                    dx = 1; dy = 0; dz = 0; len = 1;
                } else if (p % 8 == 3) {
                    dx = 0; dy = r.nextBoolean() ? 1 : -1; dz = 0; len = 1;
                } else if (p % 8 == 5) {
                    dx = 0; dy = 0; dz = r.nextBoolean() ? 1 : -1; len = 1;
                }
                float x1 = (float) (x + dx / len * rad * f);
                float y1 = (float) (y + dy / len * rad * f);
                float z1 = (float) (z + dz / len * rad * f);
                if (!m.covers(x1, y1, z1)) {
                    continue;
                }
                probes++;
                assertArrayEquals(VertexSorting.byDistance(x1, y1, z1).sort(c), order, "round " + round + " probe " + p);
            }
        }
        System.out.printf("SortMemoTest: %d memos, %d with a radius, %d cameras inside checked%n", memos, nonZero, probes);
        assertTrue(probes > 1000);
    }

    /** ExactSort with a remembered order along flight paths: every result is vanilla's permutation. */
    @Test
    void flightKeepsVanillaOrder() {
        Random r = new Random(7);
        long reused0 = ExactSort.REUSED.get();
        int sorts = 0, gated = 0;
        for (int path = 0; path < 120; path++) {
            Vector3f[] c = section(r, path % 3);
            Holder h = new Holder();
            float x = cam(r, 80), y = cam(r, 40), z = cam(r, 80);
            float vx = (r.nextFloat() - 0.5f) * 3, vy = (r.nextFloat() - 0.5f), vz = (r.nextFloat() - 0.5f) * 3;
            for (int step = 0; step < 60; step++) {
                SortMemo before = h.m;
                if (before != null && before.covers(x, y, z)) {
                    gated++;
                    assertArrayEquals(VertexSorting.byDistance(x, y, z).sort(c), before.order, "gate path " + path + " step " + step);
                } else {
                    int[] ours = new ExactSort(x, y, z, h).sort(c);
                    sorts++;
                    assertArrayEquals(VertexSorting.byDistance(x, y, z).sort(c), ours, "sort path " + path + " step " + step);
                }
                x += vx * (r.nextFloat() * 0.5f + 0.75f);
                y += vy;
                z += vz;
            }
        }
        System.out.printf("SortMemoTest flight: %d sorts (%d kept the previous order), %d resorts not needed%n", sorts, ExactSort.REUSED.get() - reused0, gated);
    }

    /**
     * Not a gate: CPU time of the resorts of one flight past water and glass sections, vanilla's sort against the radix
     * sort alone and against radix plus the memo (run with AM_SORT_BENCH=1 in the environment).
     */
    @Test
    void flightBench() {
        if (System.getenv("AM_SORT_BENCH") == null) {
            return;
        }
        Random r = new Random(3);
        String[] names = {"water 16x16", "glass build", "water + panes", "glass maze"};
        Vector3f[][] secs = new Vector3f[4][];
        secs[0] = new Vector3f[256];
        for (int i = 0; i < 256; i++) {
            secs[0][i] = new Vector3f(i % 16 + 0.5f, 14.888f, i / 16 + 0.5f);
        }
        java.util.List<Vector3f> g = new java.util.ArrayList<>();
        for (int a = 0; a < 12; a++) {
            for (int b = 0; b < 8; b++) {
                // a hollow glass box 12 x 8 x 12: its four walls, both faces of each pane-like layer
                g.add(new Vector3f(2 + a + 0.5f, 3 + b + 0.5f, 2));
                g.add(new Vector3f(2 + a + 0.5f, 3 + b + 0.5f, 14));
                g.add(new Vector3f(2, 3 + b + 0.5f, 2 + a + 0.5f));
                g.add(new Vector3f(14, 3 + b + 0.5f, 2 + a + 0.5f));
            }
        }
        secs[1] = g.toArray(new Vector3f[0]);
        java.util.List<Vector3f> w = new java.util.ArrayList<>(java.util.Arrays.asList(secs[0]));
        for (int i = 0; i < 16 * 6; i++) {
            w.add(new Vector3f(i % 16 + 0.5f, 15 + 0.5f + (i / 16) % 3, 8 + (i / 48) * 0.125f));
        }
        secs[2] = w.toArray(new Vector3f[0]);
        // a section full of glass pane walls: 3,000 faces on lattice positions
        secs[3] = new Vector3f[3000];
        for (int i = 0; i < 3000; i++) {
            secs[3][i] = r.nextBoolean() ? new Vector3f(r.nextInt(16) + 0.5f, r.nextInt(16) + 0.5f, r.nextInt(8) * 2 + 0.5625f)
                    : new Vector3f(r.nextInt(8) * 2 + 0.4375f, r.nextInt(16) + 0.5f, r.nextInt(16) + 0.5f);
        }
        for (int s = 0; s < 4; s++) {
            Vector3f[] c = secs[s];
            long tv = 0, tr = 0, tm = 0;
            int steps = 0, gated = 0;
            long reused0 = ExactSort.REUSED.get();
            long repaired0 = ExactSort.REPAIRED.get();
            for (int rep = 0; rep < 30; rep++) {
                Holder h = new Holder();
                // flight 6 blocks above the section top, 1.5 blocks per resort, from 60 blocks before to 60 after
                for (float x = -60; x <= 76; x += 1.5f) {
                    float y = 22f + (rep % 3), z = 8.3f + rep * 0.7f;
                    long t0 = System.nanoTime();
                    int[] v = VertexSorting.byDistance(x, y, z).sort(c);
                    long t1 = System.nanoTime();
                    int[] q = new ExactSort(x, y, z).sort(c);
                    long t2 = System.nanoTime();
                    SortMemo m = h.m;
                    int[] o;
                    if (m != null && m.covers(x, y, z)) {
                        o = m.order;
                        gated++;
                    } else {
                        o = new ExactSort(x, y, z, h).sort(c);
                    }
                    long t3 = System.nanoTime();
                    if (rep >= 10) {
                        tv += t1 - t0;
                        tr += t2 - t1;
                        tm += t3 - t2;
                        steps++;
                    }
                    assertArrayEquals(v, q);
                    assertArrayEquals(v, o);
                }
            }
            System.out.printf("flight %-14s %4d quads, %d resorts: vanilla %.1f us, radix %.1f us, memo %.1f us per resort; %d not needed, %d kept after the O(n) check, %d repaired%n",
                    names[s], c.length, steps, tv / 1e3 / steps, tr / 1e3 / steps, tm / 1e3 / steps, gated, ExactSort.REUSED.get() - reused0,
                    ExactSort.REPAIRED.get() - repaired0);
        }
    }

    private static final class Holder implements SortedSection {
        volatile SortMemo m;

        @Override
        public SortMemo antimatter$lastSort() {
            return m;
        }

        @Override
        public void antimatter$lastSort(SortMemo m) {
            this.m = m;
        }
    }
}
