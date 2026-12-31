package ee.vance.antimatter.boot;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The stitcher's region search (a line-for-line copy of vanilla 1.21.1's Stitcher.Region.add and addToStorage/expand)
 * with and without the "refused this size before" skip: same positions and atlas size for thousands of random
 * sprite sets shaped like real atlases (mostly 16x16, some larger, odd sizes, mip padding).
 */
class StitchPruneTest {
    record Holder(int id, int w, int h) {
    }

    static final class Region {
        final int x, y, w, h;
        List<Region> sub;
        Holder holder;
        int rw = -1, rh = -1;

        Region(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        boolean add(Holder hd, boolean prune) {
            if (prune && rw == hd.w && rh == hd.h) {
                return false;
            }
            boolean r = addVanilla(hd, prune);
            if (!r && prune) {
                rw = hd.w;
                rh = hd.h;
            }
            return r;
        }

        private boolean addVanilla(Holder hd, boolean prune) {
            if (holder != null) {
                return false;
            }
            int i = hd.w, j = hd.h;
            if (i <= w && j <= h) {
                if (i == w && j == h) {
                    holder = hd;
                    return true;
                }
                if (sub == null) {
                    sub = new ArrayList<>(1);
                    sub.add(new Region(x, y, i, j));
                    int k = w - i, l = h - j;
                    if (l > 0 && k > 0) {
                        int i1 = Math.max(h, k), j1 = Math.max(w, l);
                        if (i1 >= j1) {
                            sub.add(new Region(x, y + j, i, l));
                            sub.add(new Region(x + i, y, k, h));
                        } else {
                            sub.add(new Region(x + i, y, k, j));
                            sub.add(new Region(x, y + j, w, l));
                        }
                    } else if (k == 0) {
                        sub.add(new Region(x, y + j, i, l));
                    } else if (l == 0) {
                        sub.add(new Region(x + i, y, k, j));
                    }
                }
                for (Region r : sub) {
                    if (r.add(hd, prune)) {
                        return true;
                    }
                }
                return false;
            }
            return false;
        }

        void walk(List<int[]> out) {
            if (holder != null) {
                out.add(new int[] {holder.id, x, y});
            } else if (sub != null) {
                for (Region r : sub) {
                    r.walk(out);
                }
            }
        }
    }

    static int pow2(int v) {
        int i = v - 1;
        i |= i >> 1;
        i |= i >> 2;
        i |= i >> 4;
        i |= i >> 8;
        i |= i >> 16;
        return i + 1;
    }

    static List<int[]> stitch(List<Holder> in, boolean prune, int[] size) {
        List<Holder> list = new ArrayList<>(in);
        list.sort(Comparator.<Holder>comparingInt(hd -> -hd.h).thenComparingInt(hd -> -hd.w).thenComparingInt(Holder::id));
        List<Region> storage = new ArrayList<>();
        int sx = 0, sy = 0, max = 1 << 14;
        outer:
        for (Holder hd : list) {
            for (Region r : storage) {
                if (r.add(hd, prune)) {
                    continue outer;
                }
            }
            int i = pow2(sx), j = pow2(sy), k = pow2(sx + hd.w), l = pow2(sy + hd.h);
            boolean f1 = k <= max, f2 = l <= max;
            if (!f1 && !f2) {
                throw new IllegalStateException("full");
            }
            boolean f3 = f1 && i != k, f4 = f2 && j != l;
            boolean f = (f3 ^ f4) ? f3 : f1 && i <= j;
            Region r;
            if (f) {
                if (sy == 0) {
                    sy = l;
                }
                r = new Region(sx, 0, k - sx, sy);
                sx = k;
            } else {
                r = new Region(0, sy, sx, l - sy);
                sy = l;
            }
            r.add(hd, prune);
            storage.add(r);
        }
        List<int[]> out = new ArrayList<>();
        for (Region r : storage) {
            r.walk(out);
        }
        size[0] = sx;
        size[1] = sy;
        return out;
    }

    @Test
    void sameLayoutWithAndWithoutTheSkip() {
        Random rnd = new Random(12345);
        for (int round = 0; round < 3000; round++) {
            int n = 1 + rnd.nextInt(round < 2900 ? 400 : 4000);
            int mip = rnd.nextInt(5);
            List<Holder> hs = new ArrayList<>();
            for (int id = 0; id < n; id++) {
                int w, h;
                double p = rnd.nextDouble();
                if (p < 0.8) {
                    w = h = 16;
                } else if (p < 0.9) {
                    w = 16 << rnd.nextInt(3);
                    h = 16 << rnd.nextInt(4);
                } else {
                    w = 1 + rnd.nextInt(100);
                    h = 1 + rnd.nextInt(100);
                }
                int m = 1 << mip;
                hs.add(new Holder(id, (w + m - 1) / m * m, (h + m - 1) / m * m));
            }
            int[] s1 = new int[2], s2 = new int[2];
            List<int[]> a = stitch(hs, false, s1), b = stitch(hs, true, s2);
            assertEquals(s1[0], s2[0]);
            assertEquals(s1[1], s2[1]);
            assertEquals(a.size(), b.size());
            for (int i = 0; i < a.size(); i++) {
                assertEquals(a.get(i)[0], b.get(i)[0], "round " + round);
                assertEquals(a.get(i)[1], b.get(i)[1], "round " + round);
                assertEquals(a.get(i)[2], b.get(i)[2], "round " + round);
            }
        }
    }
}
