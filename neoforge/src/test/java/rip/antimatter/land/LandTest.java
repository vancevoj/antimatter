package rip.antimatter.land;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LandTest {
    private static final int N = LandKey.SIZE, RIM = LandMesher.RIM;

    @Test
    void theDistanceGlides() {
        assertEquals(4096, LandPace.glide(0, 4096, 5_000_000L)); // the first picture is there at once
        double seen = 4096;
        int frames = 0;
        for (; seen > 1024; frames++) {
            double next = LandPace.glide(seen, 1024, 10_000_000L);
            assertTrue(next < seen && next > seen * .98);
            seen = next;
        }
        assertEquals(80, frames, 2); // a quarter as far in 0.8 seconds
        for (frames = 0; seen < 4096; frames++) seen = LandPace.glide(seen, 4096, 10_000_000L);
        assertEquals(240, frames, 2);
        assertEquals(4096, LandPace.glide(seen, 4096, 10_000_000L));
    }

    @Test
    void columnsKeepWhatTheyAreMadeOf() {
        long c = LandColumn.of(LandColumn.TREE, 319, -64, 0x123456, 13, true);
        assertEquals(LandColumn.TREE, LandColumn.kind(c));
        assertEquals(319, LandColumn.top(c));
        assertEquals(-64, LandColumn.ground(c));
        assertEquals(0x123456, LandColumn.rgb(c));
        assertEquals(13, LandColumn.light(c));
        assertTrue(LandColumn.grassy(c) && LandColumn.known(c) && LandColumn.solid(c) && !LandColumn.seen(c));
        assertTrue(LandColumn.seen(LandColumn.markSeen(c)));
        assertEquals(LandColumn.look(c), LandColumn.look(LandColumn.markSeen(c)));
        assertTrue(LandColumn.known(LandColumn.nothing()) && !LandColumn.solid(LandColumn.nothing()));
    }

    @Test
    void fourColumnsBecomeOne() {
        long low = LandColumn.of(LandColumn.GROUND, 60, 60, 0x404040, 0, false), high = LandColumn.of(LandColumn.GROUND, 63, 63, 0x404040, 7, false), sea = LandColumn.of(LandColumn.WATER, 63, 40, 0x0000FF, 0, false);
        long m = LandColumn.merge(low, low, high, high);
        assertEquals(62, LandColumn.top(m));
        assertEquals(7, LandColumn.light(m));
        assertEquals(LandColumn.WATER, LandColumn.kind(LandColumn.merge(low, sea, sea, sea)));
        assertEquals(0x0000FF, LandColumn.rgb(LandColumn.merge(low, sea, sea, sea)));
        assertEquals(0, LandColumn.merge(0, 0, 0, 0));
        assertEquals(low, LandColumn.merge(low, low, low, low));
        assertTrue(LandColumn.seen(LandColumn.merge(LandColumn.markSeen(low), LandColumn.markSeen(high), 0, 0)));
        assertFalse(LandColumn.solid(LandColumn.merge(LandColumn.nothing(), LandColumn.nothing(), LandColumn.nothing(), low)));
    }

    @Test
    void keysNameEveryPlaceOfTheWorld() {
        for (int level : new int[]{0, 3, LandKey.TOP_LEVEL}) {
            for (int x : new int[]{0, 5, -1, -937_500, 937_499}) {
                long k = LandKey.of(level, x, -x - 1);
                assertEquals(level, LandKey.level(k));
                assertEquals(x, LandKey.x(k));
                assertEquals(-x - 1, LandKey.z(k));
                for (int i = 0; level > 0 && i < 4; i++) assertEquals(k, LandKey.parent(LandKey.child(k, i)));
            }
        }
    }

    // ---- rectangles, read back the way the shader does

    private record Rect(int x, int z, int w, int l, int side, int top, int drop, int colour, int light) {
    }

    private static List<Rect> read(LandMesher.Mesh m) {
        List<Rect> out = new ArrayList<>();
        for (int i = 0; i < m.count(); i++) {
            int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1];
            if (i % LandMesher.PAGE == 0) {
                assertEquals(LandKey.x(m.key()), a << 11 >> 11);
                assertEquals(LandKey.z(m.key()), (a >>> 21 | b << 11) << 11 >> 11);
                assertEquals(LandKey.level(m.key()), b >>> 10 & 31);
                continue;
            }
            int side = a >>> 20 & 7, l = a >>> 15 & 31;
            out.add(new Rect(a & 31, a >>> 5 & 31, (a >>> 10 & 31) + 1, l + 1, side, LandMesher.top(b), side == 0 ? 0 : LandMesher.drop(a, b), b & 0xFFFF, a >>> 23 & 15));
        }
        return out;
    }

    private static long[] hills(int seed, int steps) {
        long[] c = new long[RIM * RIM];
        Random r = new Random(seed);
        for (int i = 0; i < c.length; i++) c[i] = r.nextInt(40) == 0 ? LandColumn.nothing() : LandColumn.of(LandColumn.GROUND, 60 + r.nextInt(steps) * 3, 60, r.nextInt(2) * 0xFFFFFF, r.nextInt(2) * 9, false);
        return c;
    }

    @Test
    void topsCoverEveryColumnOnce() {
        for (long key : new long[]{LandKey.of(0, -3, 7), LandKey.of(2, 100_000, -100_001), LandKey.of(6, -1, 0)}) {
            long[] c = hills(3, 4);
            LandMesher.Mesh m = new LandMesher().mesh(key, c);
            int[] over = new int[N * N];
            for (Rect r : read(m)) {
                if (r.side != 0) continue;
                for (int z = r.z; z < r.z + r.l; z++) {
                    for (int x = r.x; x < r.x + r.w; x++) {
                        long v = c[(z + 1) * RIM + x + 1];
                        over[z * N + x]++;
                        assertEquals(LandMesher.height(v, LandKey.level(key)), r.top);
                        assertTrue(Math.abs(LandColumn.top(v) - r.top) <= (1 << LandKey.level(key)) / 4);
                        assertEquals(LandMesher.pack565(LandColumn.rgb(v)), r.colour);
                        assertEquals(LandColumn.light(v), r.light);
                    }
                }
                int cut = LandKey.level(key) <= LandView.CUT_LEVEL ? 16 >> LandKey.level(key) : N;
                assertEquals(r.x / cut, (r.x + r.w - 1) / cut);
                assertEquals(r.z / cut, (r.z + r.l - 1) / cut);
            }
            for (int i = 0; i < over.length; i++) assertEquals(LandColumn.solid(c[(i / N + 1) * RIM + i % N + 1]) ? 1 : 0, over[i]);
        }
    }

    @Test
    void wallsCloseEveryStepAndSkirtsHangBelow() {
        long[] c = hills(5, 5);
        LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(0, 0, 0), c);
        int[][] wall = new int[5][N * N], skirt = new int[5][N * N];
        for (int i = m.starts()[1]; i < m.starts()[LandMesher.BORDERS]; i++) {
            if (i % LandMesher.PAGE == 0) continue;
            int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], side = a >>> 20 & 7, top = LandMesher.top(b), drop = LandMesher.drop(a, b);
            boolean hangs = i >= m.starts()[LandMesher.SKIRTS];
            int group = hangs ? LandMesher.SKIRTS + side - 1 : side;
            assertTrue(i >= m.starts()[group] && i < m.starts()[group + 1]);
            for (int k = 0; k <= (a >>> 10 & 31); k++) {
                int x = (a & 31) + (side <= 2 ? k : 0), z = (a >>> 5 & 31) + (side <= 2 ? 0 : k), own = LandColumn.top(c[(z + 1) * RIM + x + 1]);
                (hangs ? skirt : wall)[side][z * N + x] = drop;
                if (!hangs) assertEquals(own, top);
                else assertTrue(top <= own);
            }
        }
        int[] step = {0, -RIM, RIM, -1, 1};
        for (int side = 1; side < 5; side++) {
            for (int i = 0; i < N * N; i++) {
                int at = (i / N + 1) * RIM + i % N + 1;
                if (!LandColumn.solid(c[at])) continue;
                int need = LandColumn.solid(c[at + step[side]]) ? LandColumn.top(c[at]) - LandColumn.top(c[at + step[side]]) : LandMesher.rim(0); // an island over nothing is thin at its edge
                boolean rim = side == 1 ? i / N == 0 : side == 2 ? i / N == N - 1 : side == 3 ? i % N == 0 : i % N == N - 1;
                assertTrue(wall[side][i] >= need);
                // Deeper, or where none is needed: only inside the ground, so never at the last column of a run.
                if (need <= 0 && wall[side][i] > 0) assertTrue(LandColumn.solid(c[at + step[side]]));
                assertEquals(rim ? 4 : 0, skirt[side][i]);
            }
        }
        assertEquals(m.count(), m.starts()[LandMesher.GROUPS]);
    }

    /** Where a wall is made of two parts they meet exactly: no gap, and never two in one place, which would flicker. Trees with crowns: LandTreeTest. */
    @Test
    void theTwoPartsOfAWallMeet() {
        java.util.Random r = new java.util.Random(11);
        for (int level = 0; level < 5; level++) {
            for (int round = 0; round < 40; round++) {
                long[] c = new long[RIM * RIM];
                for (int i = 0; i < c.length; i++) {
                    int top = 64 + r.nextInt(3) * r.nextInt(3) * r.nextInt(12) << level / 2, kind = r.nextInt(3);
                    c[i] = kind == 0 && level > LandMesher.SHAPES ? LandColumn.of(LandColumn.TREE, top + 5 + r.nextInt(4), top, 0x335522, 0, false) : LandColumn.of(LandColumn.GROUND, top, top, kind == 1 ? 0x55AA55 : 0xF4F8F8, 0, r.nextInt(8) > 0);
                    if (r.nextBoolean()) c[i] = LandColumn.markSeen(c[i]);
                }
                LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, 0, 0), c);
                Map<Integer, java.util.TreeMap<Integer, Integer>> parts = new HashMap<>();
                for (int i = m.starts()[1]; i < m.starts()[5]; i++) {
                    if (i % LandMesher.PAGE == 0) continue;
                    int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], side = a >>> 20 & 7, top = LandMesher.top(b), drop = LandMesher.drop(a, b);
                    for (int k = 0; k <= (a >>> 10 & 31); k++) {
                        int at = (a & 31) + (side <= 2 ? k : 0) + N * ((a >>> 5 & 31) + (side <= 2 ? 0 : k)) + N * N * side;
                        assertNull(parts.computeIfAbsent(at, x -> new java.util.TreeMap<>()).put(top, top - drop));
                    }
                }
                parts.values().forEach(w -> {
                    Integer above = null; // very high ones are cut into more
                    for (var part : w.descendingMap().entrySet()) {
                        if (above != null) assertEquals(above, part.getKey());
                        above = part.getValue();
                    }
                });
            }
        }
    }

    /** The colour of a whole side, five, six and five bits: of grass on earth the grass is written down, and the skin says how much of the earth is seen. */
    private static int side(LandMesher.Mesh m, int i) {
        int c = m.slots()[2 * i + 1] & 0xFFFF;
        return LandMesher.pack565(LandSkin.wall(m.slots()[2 * i] >>> 27, (c >> 11 & 31) * 255 / 31 << 16 | (c >> 5 & 63) * 255 / 63 << 8 | (c & 31) * 255 / 31));
    }

    private static Set<Integer> sides(long[] c, int level) {
        LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, 0, 0), c);
        Set<Integer> out = new HashSet<>();
        for (int i = m.starts()[1]; i < m.starts()[5]; i++) if (i % LandMesher.PAGE != 0) out.add(side(m, i));
        return out;
    }

    private static long[] cliff(int high, int rgb, boolean grassy, boolean seen) {
        long[] c = new long[RIM * RIM];
        for (int i = 0; i < c.length; i++) {
            int top = i % RIM < RIM / 2 ? 64 : 64 + high;
            c[i] = LandColumn.of(LandColumn.GROUND, top, top, rgb, 0, grassy);
            if (seen) c[i] = LandColumn.markSeen(c[i]);
        }
        return c;
    }

    @Test
    void aRealCliffIsEarthAboveAndStoneBelow() {
        int stone = LandMesher.pack565(0x7E7E7E);
        for (int rgb : new int[]{0x55AA55, 0xF4F8F8}) {
            assertEquals(1, sides(cliff(4, rgb, true, true), 0).size());
            assertFalse(sides(cliff(4, rgb, true, true), 0).contains(stone));
            Set<Integer> high = sides(cliff(30, rgb, true, true), 0);
            assertEquals(2, high.size());
            assertTrue(high.contains(stone));
        }
        // No earth there: snow on a mountain, gravel, sand.
        assertEquals(1, sides(cliff(30, 0xDBCFA3, false, true), 0).size());
    }

    /** As counted in real worlds: hardly any stone on hills, more and more on slopes, and never all of it. */
    @Test
    void theSteeperTheMoreStone() {
        for (boolean seen : new boolean[]{true, false}) {
            for (int level = 0; level <= LandKey.TOP_LEVEL; level++) {
                int before = 0;
                for (int drop = 0; drop < 40 << level; drop++) {
                    int now = LandMesher.stone(drop, level, seen);
                    assertTrue(now >= before && now <= 3, "level " + level + ", " + drop + " blocks down");
                    before = now;
                }
                assertEquals(3, before);
                assertEquals(0, LandMesher.stone(level == 0 ? 1 : (1 << level) / 4, level, seen), "a gentle hill keeps its earth");
                assertTrue(LandMesher.stone(3 << level, level, seen) < 3 || level > 3);
            }
        }
        // The same slope shows more stone the wider the columns are: more is hidden between them.
        for (int level = 1; level <= LandKey.TOP_LEVEL; level++) assertTrue(LandMesher.stone(2 << level, level, true) >= LandMesher.stone(2 << level - 1, level - 1, true));
    }

    /** The mesher remembers the last side it has painted: every wall must still have the look of its own column. */
    @Test
    void everyWallHasTheLookOfItsColumn() {
        Random r = new Random(5);
        int[] colours = {0x55AA55, 0xF4F8F8, 0x7E7E7E};
        for (int level = 0; level < 4; level++) {
            long[] c = new long[RIM * RIM];
            for (int i = 0; i < c.length; i++) {
                int top = 64 + r.nextInt(Math.max(10, 3 << level >> 1) + 1); // no lone peak, those are lowered
                c[i] = r.nextInt(5) == 0 ? LandColumn.water(top, top - 1 - r.nextInt(7), 0x3F76E4, 0, 1) : LandColumn.of(LandColumn.GROUND, top, top, colours[r.nextInt(3)], r.nextInt(2) * 7, r.nextBoolean());
            }
            LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, 0, 0), c);
            for (int side = 1; side < 5; side++) {
                int step = new int[]{0, -RIM, RIM, -1, 1}[side];
                for (int i = m.starts()[side]; i < m.starts()[side + 1]; i++) {
                    if (i % LandMesher.PAGE == 0) continue;
                    int a = m.slots()[i * 2], at = ((a >>> 5 & 31) + 1) * RIM + (a & 31) + 1;
                    if ((a >>> 20 & 7) != side) continue;
                    long[] alone = new long[RIM * RIM];
                    Arrays.fill(alone, c[at + step]);
                    alone[17 * RIM + 17] = c[at];
                    LandMesher.Mesh one = new LandMesher().mesh(LandKey.of(level, 0, 0), alone);
                    int k = one.starts()[side] % LandMesher.PAGE == 0 ? one.starts()[side] + 1 : one.starts()[side];
                    assertEquals(one.slots()[2 * k + 1] & 0xFFFF, m.slots()[2 * i + 1] & 0xFFFF, "level " + level + ", side " + side);
                    assertEquals(one.kinds()[k], m.kinds()[i]);
                }
            }
        }
    }

    private static int bright(int colour) {
        return (colour >> 5 & 63) * 2;
    }

    /** A thin layer lies on the earth of plains: every step is brown. Whole blocks of it lie in groves and on mountains: small steps are white there, high ones show what is below. */
    @Test
    void snowIsALayerOrWholeBlocks() {
        for (boolean grassy : new boolean[]{true, false}) {
            for (boolean seen : new boolean[]{true, false}) {
                int white = LandMesher.pack565(0xF4F8F8), before = 999;
                for (int drop : new int[]{1, 2, 4, 30}) {
                    long[] c = cliff(drop, 0xF4F8F8, grassy, seen);
                    for (int i = 0; i < c.length; i++) c[i] = LandColumn.markDrift(c[i]);
                    int now = sides(c, 0).stream().mapToInt(LandTest::bright).min().orElseThrow();
                    if (drop == 1 && seen) assertTrue(now > bright(white) * 8 / 10 && sides(c, 0).size() == 1, "white, with the shadow of the step");
                    if (drop < 30) assertTrue(now < before, "the deeper the less snow: " + drop); // stone is brighter than earth again
                    before = now;
                }
                assertTrue(before < bright(white) * 2 / 3);
                assertTrue(sides(cliff(1, 0xF4F8F8, grassy, seen), 0).stream().allMatch(x -> bright(x) < bright(white) - 10));
            }
        }
        for (boolean seen : new boolean[]{true, false}) for (int level = 0; level <= LandKey.TOP_LEVEL; level++) {
            int before = 4;
            for (int drop = 1; drop < 20 << level; drop++) {
                int now = LandMesher.snow(drop, level, seen);
                assertTrue(now <= before && now > 0);
                before = now;
            }
            assertEquals(1, before);
        }
        long two = LandColumn.markDrift(LandColumn.of(LandColumn.GROUND, 90, 90, 0xF4F8F8, 0, true)), higher = LandColumn.markDrift(LandColumn.of(LandColumn.GROUND, 94, 94, 0xF4F8F8, 0, true));
        assertTrue(LandColumn.drift(LandColumn.merge(two, two, higher, higher)) && !LandColumn.icy(two));
    }

    @Test
    void spikesOfIceAreBlueUnderTheirSnow() {
        long[] c = cliff(20, 0xF4F8F8, false, true);
        for (int i = 0; i < c.length; i++) c[i] = LandColumn.markIcy(c[i]);
        int side = sides(c, 0).iterator().next();
        assertEquals(1, sides(c, 0).size());
        assertTrue((side & 31) > (side >> 11 & 31) + 6, "blue, not grey");
        assertTrue(LandColumn.icy(LandColumn.merge(c[0], c[0], c[RIM - 1], c[RIM - 1])));
        assertFalse(LandColumn.icy(LandColumn.water(63, 50, 0x3F76E4, 0, 1)), "gravel under water has the same number");
    }

    @Test
    void flatLandIsAFewRectangles() {
        long[] c = new long[RIM * RIM];
        Arrays.fill(c, LandColumn.of(LandColumn.GROUND, 64, 64, 0x55AA55, 0, true));
        assertEquals(1, read(new LandMesher().mesh(LandKey.of(5, 1, 1), c)).stream().filter(r -> r.side == 0).count());
        assertEquals(4, read(new LandMesher().mesh(LandKey.of(0, 1, 1), c)).stream().filter(r -> r.side == 0).count());
        // Stairs: one wall for every step and chunk, whatever the neighbours at the ends look like.
        for (int i = 0; i < c.length; i++) c[i] = LandColumn.of(LandColumn.GROUND, 64 + i / RIM / 4, 64, 0x55AA55, 0, true);
        LandMesher.Mesh stairs = new LandMesher().mesh(LandKey.of(0, 1, 1), c);
        assertTrue(stairs.starts()[5] - stairs.starts()[1] <= 18, "walls " + (stairs.starts()[5] - stairs.starts()[1]));
        assertTrue(new LandMesher().mesh(LandKey.of(0, 1, 1), new long[RIM * RIM]).empty());
    }

    // ---- memory pages

    @Test
    void pagesComeBackWhole() {
        LandPool p = new LandPool(100);
        Random r = new Random(1);
        List<int[]> held = new ArrayList<>();
        Set<Integer> taken = new HashSet<>();
        for (int i = 0; i < 5000; i++) {
            if (r.nextBoolean()) {
                int n = 1 + r.nextInt(9), at = p.take(n);
                if (at < 0) {
                    if (i % 7 == 0) p.grow(p.pages() + 10);
                    continue;
                }
                for (int k = 0; k < n; k++) assertTrue(taken.add(at + k) && at + k < p.pages());
                held.add(new int[]{at, n});
            } else if (!held.isEmpty()) {
                int[] h = held.remove(r.nextInt(held.size()));
                for (int k = 0; k < h[1]; k++) taken.remove(h[0] + k);
                p.give(h[0], h[1]);
            }
            assertEquals(p.pages() - taken.size(), p.free());
        }
        for (int[] h : held) p.give(h[0], h[1]);
        assertEquals(0, p.take(p.pages()));
        assertThrows(IllegalStateException.class, () -> {
            p.give(0, 1);
            p.give(0, 1);
        });
    }

    // ---- the choice of pieces

    private static LandView.Eye eye(double x, double z, double reach, int range) {
        return new LandView.Eye(x, 80, z, 1, 0, reach, range, 200, 0);
    }

    /** How often every place around the eye is covered, on a grid of 32 blocks. */
    private static int[] covered(long[] draw, double x, double z, int range) {
        int side = range / 32, cx = (int) Math.floor(x / 32), cz = (int) Math.floor(z / 32);
        int[] out = new int[4 * side * side];
        for (long k : draw) {
            int w = 1 << LandKey.level(k), x0 = LandKey.x(k) * w - cx + side, z0 = LandKey.z(k) * w - cz + side;
            for (int j = Math.max(0, z0); j < Math.min(2 * side, z0 + w); j++) for (int i = Math.max(0, x0); i < Math.min(2 * side, x0 + w); i++) out[j * 2 * side + i]++;
        }
        return out;
    }

    @Test
    void theLandHasNoHolesAndNothingTwiceWhileItIsRefined() {
        Set<Long> ready = new HashSet<>();
        LandView.Eye eye = eye(-1234.5, 777, 250, 4096);
        for (int round = 0; round < 400; round++) {
            LandView.Choice c = LandView.choose(eye, ready::contains);
            int most = Arrays.stream(covered(c.draw(), eye.x(), eye.z(), 2048)).max().orElse(0), least = Arrays.stream(covered(c.draw(), eye.x(), eye.z(), 2048)).min().orElse(0);
            assertTrue(most <= 1, "twice in round " + round);
            // The coarsest pieces come first, and from then on the land is whole.
            if (Arrays.stream(c.missing()).noneMatch(k -> LandKey.level(k) == LandView.topLevel(4096))) assertEquals(1, least, "a hole in round " + round);
            if (c.missing().length == 0) {
                assertTrue(c.draw().length > 100);
                return;
            }
            for (int i = 0; i < Math.min(40, c.missing().length); i++) ready.add(c.missing()[i]);
        }
        throw new AssertionError("never finished");
    }

    @Test
    void closePiecesAreFineAndCanBeCut() {
        LandView.Eye eye = eye(0, 0, 30, 8192);
        Set<Long> all = new HashSet<>();
        LandView.Choice c = LandView.choose(eye, k -> true);
        double before = 0;
        for (long k : c.draw()) {
            assertTrue(all.add(k));
            double w = LandKey.width(LandKey.level(k)), dx = Math.max(0, Math.max(LandKey.x(k) * w, -(LandKey.x(k) + 1) * w)), dz = Math.max(0, Math.max(LandKey.z(k) * w, -(LandKey.z(k) + 1) * w)), d = Math.hypot(dx, dz);
            if (d <= 200) assertTrue(LandKey.level(k) <= LandView.CUT_LEVEL);
            assertTrue(LandKey.level(k) == 0 || d >= 30 * (1 << LandKey.level(k)));
            assertTrue(d >= before - .01, "near ones first");
            before = d;
        }
    }

    // ---- directions

    @Test
    void aWindowShowsWhatIsBehindIt() {
        Random r = new Random(2);
        for (int i = 0; i < 20_000; i++) {
            double angle = r.nextDouble() * Math.PI * 2, x = Math.cos(angle), z = Math.sin(angle), far = 100 + r.nextDouble() * 5000, near = 20 + r.nextDouble() * 60, w = 16 << r.nextInt(6);
            // A box behind another one, both on one line from the eye.
            long hole = LandWindow.over(x * near - 8, z * near - 8, x * near + 8, z * near + 8), land = LandWindow.over(x * far - r.nextDouble() * w, z * far - r.nextDouble() * w, x * far + r.nextDouble() * w, z * far + r.nextDouble() * w);
            assertNotEquals(0, hole & land);
        }
        assertEquals(LandWindow.ALL, LandWindow.over(-1, -1, 1, 1));
        assertEquals(0, LandWindow.wider(LandWindow.over(100, -5, 110, 5)) & LandWindow.over(-110, -5, -100, 5));
        assertTrue(Long.bitCount(LandWindow.over(100, 100, 110, 110)) <= 3);
    }

    // ---- the pace

    /** Plays so many frames of a graphics card for which the land costs something. */
    private static int play(LandPace p, int frames, long base, java.util.function.DoubleUnaryOperator costs, long limit) {
        long now = 1;
        int changes = 0;
        double last = p.pixels();
        Random r = new Random(4);
        for (int i = 0; i < frames; i++) {
            long frame = Math.max(limit, (long) (base * (1 + r.nextGaussian() * .03) + costs.applyAsDouble(p.pixels()) * (p.twice() ? 2 : 1)) + (i % 40 == 0 ? base : 0));
            p.frame(now += frame, frame, 0, false);
            if (p.pixels() != last) changes++;
            last = p.pixels();
        }
        return changes;
    }

    @Test
    void aSlowCardGetsCoarserLandAndAFastOneFinerLand() {
        LandPace slow = new LandPace(3, 2, 4096, 8192, 4), fast = new LandPace(3, 2, 4096, 8192, 4);
        play(slow, 40_000, 10_000_000, px -> 3_000_000, 0);
        play(fast, 40_000, 10_000_000, px -> 20_000, 0);
        assertEquals(9, slow.pixels(), 1e-9);
        assertEquals(1024, slow.range());
        assertEquals(2, fast.pixels(), 1e-9);
        assertEquals(8192, fast.range());
    }

    /** What is near is seen most: first it gets fine, then the horizon moves away. On every class it starts finer than Medium, and on a card of its own finer than High. */
    @Test
    void theLandGetsFineBeforeItGoesFar() {
        long gb = 1L << 30;
        for (int card = 0; card < 3; card++) {
            LandPace[] p = new LandPace[2];
            for (int i = 0; i < 2; i++) p[i] = LandPace.forCard(card == 0, card == 1 ? 4L << 20 : 8L << 20, 16, 4 * gb);
            double before = p[0].pixels();
            int start = p[0].range();
            assertTrue(before < LandWish.pixels("medium"));
            play(p[0], 1_500, 8_000_000, px -> 20_000, 0);
            assertTrue(p[0].pixels() < before && p[0].range() == start, "finer first: " + p[0].pixels() + ", " + p[0].range());
            play(p[1], 40_000, 8_000_000, px -> 20_000, 0);
            assertTrue(p[1].range() > start, "then farther");
        }
        assertTrue(LandPace.forCard(false, 8L << 20, 16, 4 * gb).pixels() < LandWish.pixels("high"));
        // Too much for this computer: coarser again after a few measurements, as before.
        LandPace weak = LandPace.forCard(true, 0, 8, 4 * gb);
        play(weak, 40_000, 10_000_000, px -> 4e7 / (px * px), 0);
        assertTrue(weak.pixels() > 5, weak.pixels() + " pixels");
    }

    /** A detail the player has chosen stays. Only the distance is left to give, and for Ultra the land may cost more before it does. */
    @Test
    void ultraIsNotPaidForWithTheHorizon() {
        for (double pixels : new double[]{0, 5, 3, 1.8}) {
            LandPace p = new LandPace(3, 2, 4096, 16384, 4);
            p.wish(0, pixels, 0);
            play(p, 40_000, 4_000_000, px -> 700_000, 0); // the allowance is 0.33 ms
            if (pixels > 0) assertEquals(pixels, p.pixels(), 1e-9);
            assertEquals(pixels == 1.8 ? 4096 : pixels == 3 ? 4096 : 1024, Math.min(4096, p.range()), "at " + pixels);
        }
        LandPace far = new LandPace(3, 2, 4096, 16384, 4);
        far.wish(0, 1.8, 0);
        play(far, 40_000, 4_000_000, px -> 5_000_000, 0);
        assertEquals(1024, far.range(), "too much is too much");
    }

    /** A view far into the land: Ultra up to 4096 blocks took more than a whole frame at 240 Hz. Best Graphics has the land at its part after two measurements, and everything is back when there is time again. */
    @Test
    void withBestGraphicsLandFitsAtOnce() {
        LandPace p = new LandPace(4, 3, 4096, 8192, 4);
        p.wish(0, 1.3, 0);
        p.budget(1_500_000, true);
        java.util.function.DoubleUnaryOperator costs = px -> 1_150_000 * Math.log(p.range() / 256.) / Math.log(2) * 1.69 / (px * px);
        play(p, 1_500, 1_700_000, costs, 0);
        assertEquals(1024, p.range());
        assertTrue(p.pixels() > 1.3 && p.pixels() <= 2.6, p.pixels() + " pixels");
        assertTrue(costs.applyAsDouble(p.pixels()) < 1_500_000 * 1.25);
        p.budget(9_000_000, false);
        play(p, 60_000, 1_700_000, costs, 0);
        assertEquals(1.3, p.pixels(), 1e-9);
        assertTrue(p.range() >= 4096, p.range() + " blocks");
        p.budget(0, true);
        assertEquals(1.3, p.pixels(), 1e-9, "only Best Graphics does this");
    }

    /** What is locked under Best Graphics is not taken back, however much it costs. What was only chosen may be less for a while. */
    @Test
    void lockedLandStaysAsItWasChosen() {
        for (int locks = 0; locks < 4; locks++) {
            boolean range = (locks & 1) != 0, detail = (locks & 2) != 0;
            LandPace p = new LandPace(4, 3, 4096, 8192, 4);
            p.wish(4096, 1.3, 0);
            p.keep(range, detail);
            p.budget(1_500_000, true);
            java.util.function.DoubleUnaryOperator costs = px -> 1_150_000 * Math.log(p.range() / 256.) / Math.log(2) * 1.69 / (px * px);
            play(p, 12_000, 1_700_000, costs, 0);
            assertEquals(range ? 4096 : 1024, p.range(), "distance locked: " + range);
            if (detail) assertEquals(1.3, p.pixels(), 1e-9);
            else assertTrue(p.pixels() > 1.3, p.pixels() + " pixels");
            p.budget(0, true);
            assertEquals(4096, p.range(), "only Best Graphics takes anything back");
            assertEquals(1.3, p.pixels(), 1e-9);
        }
    }

    @Test
    void theCostSettlesInsteadOfSwinging() {
        LandPace p = new LandPace(3, 2, 4096, 4096, 4);
        play(p, 20_000, 5_000_000, px -> 4e6 / (px * px), 0);
        int changes = play(p, 60_000, 5_000_000, px -> 4e6 / (px * px), 0);
        assertTrue(changes <= 12, changes + " changes in five minutes");
        assertTrue(4e6 / (p.pixels() * p.pixels()) < 5_000_000 * .1, p.pixels() + " pixels");
    }

    @Test
    void withBestGraphicsLandNeverBecomesLessWhileFramesAreInTime() {
        // The click: with VSync the card runs slower, and the same land costs four times as much.
        for (long budget : new long[]{-1, 290_000}) {
            LandPace p = new LandPace(3, 2, 4096, 16384, 4);
            p.budget(budget, false);
            play(p, 40_000, 1_000_000, px -> 1_200_000, 0);
            assertEquals(1_200_000, p.cost(), 100_000);
            assertEquals(3, p.pixels(), 1e-9);
            assertEquals(4096, p.range());
        }
        // Much is left: further and finer.
        LandPace much = new LandPace(3, 2, 4096, 16384, 4);
        much.budget(2_400_000, false);
        play(much, 60_000, 1_000_000, px -> 300_000, 0);
        assertEquals(2, much.pixels(), 1e-9);
        assertEquals(16384, much.range());
        // The highest frame rate had cut it down before: it starts from the beginning and grows.
        LandPace cut = new LandPace(3, 2, 4096, 16384, 4);
        play(cut, 40_000, 1_000_000, px -> 1_200_000, 0);
        assertEquals(9, cut.pixels(), 1e-9);
        assertEquals(1024, cut.range());
        cut.budget(-1, false);
        assertEquals(3, cut.pixels(), 1e-9);
        assertEquals(4096, cut.range());
        // Nothing else can give way any more.
        LandPace little = new LandPace(3, 2, 4096, 16384, 4);
        little.budget(290_000, true);
        play(little, 40_000, 1_000_000, px -> 1_200_000, 0);
        assertTrue(little.pixels() > 3, little.pixels() + " pixels");
    }

    @Test
    void theCostIsFoundAmongNoisyFrames() {
        for (double cost : new double[]{0, 100_000, 600_000}) {
            LandCost c = new LandCost();
            Random r = new Random(6);
            long now = 1;
            int answers = 0;
            for (int i = 0; answers < 3 && i < 100_000; i++) {
                long frame = (long) (1_200_000 * (1 + r.nextGaussian() * .04) + cost * (c.twice() ? 2 : 1)) + (r.nextInt(50) == 0 ? 3_000_000 : 0);
                if (c.frame(now += frame, frame)) {
                    answers++;
                    assertEquals(cost, c.cost(), 60_000);
                }
            }
            assertEquals(3, answers);
        }
        // Held back by a limit: more land costs nothing that anybody could notice.
        LandPace p = new LandPace(5, 3, 2048, 4096, 2);
        play(p, 20_000, 3_000_000, px -> 500_000, 16_666_667);
        assertEquals(0, p.cost(), 1);
    }

    // ---- land behind land

    @Test
    void nothingThatCanBeSeenIsHidden() {
        Random r = new Random(8);
        int hidden = 0, all = 0;
        for (int world = 0; world < 60; world++) {
            // Squares of 64 blocks with hills of different heights, near to far, as the choice gives them.
            int side = 24;
            double[][] low = new double[side][side], high = new double[side][side];
            for (double[] row : low) for (int i = 0; i < side; i++) row[i] = 60 + (r.nextInt(6) == 0 ? r.nextInt(90) : r.nextInt(8));
            for (int z = 0; z < side; z++) for (int x = 0; x < side; x++) high[z][x] = low[z][x] + r.nextInt(12);
            double ex = side * 32 + r.nextDouble() * 64, ez = side * 32 + r.nextDouble() * 64, ey = 62 + r.nextInt(40);
            List<int[]> order = new ArrayList<>();
            for (int z = 0; z < side; z++) for (int x = 0; x < side; x++) order.add(new int[]{x, z});
            order.sort(java.util.Comparator.comparingDouble(q -> Math.hypot(Math.max(0, Math.max(q[0] * 64 - ex, ex - q[0] * 64 - 64)), Math.max(0, Math.max(q[1] * 64 - ez, ez - q[1] * 64 - 64)))));
            LandHorizon h = new LandHorizon(ex, ey, ez);
            for (int[] q : order) {
                all++;
                if (h.sees(q[0] * 64, q[1] * 64, 64, low[q[1]][q[0]], high[q[1]][q[0]])) continue;
                hidden++;
                for (int ray = 0; ray < 40; ray++) {
                    double fx = ex + (r.nextDouble() - .5) * 11, fz = ez + (r.nextDouble() - .5) * 11, fy = ey + (r.nextDouble() - .5) * 7.9;
                    double tx = (q[0] + r.nextDouble()) * 64, tz = (q[1] + r.nextDouble()) * 64, ty = high[q[1]][q[0]];
                    boolean stopped = false;
                    for (double s = 0; s < 1 && !stopped; s += .0015) {
                        double x = fx + (tx - fx) * s, y = fy + (ty - fy) * s, z = fz + (tz - fz) * s;
                        int cx = (int) Math.floor(x / 64), cz = (int) Math.floor(z / 64);
                        stopped = cx >= 0 && cz >= 0 && cx < side && cz < side && y < low[cz][cx];
                    }
                    assertTrue(stopped, "a sight line reaches a hidden piece");
                }
            }
        }
        assertTrue(hidden > all / 10, hidden + " of " + all + " hidden");
    }

    @Test
    void workersStepAsideWhenTheyAreFelt() {
        LandPace p = new LandPace(3, 2, 4096, 4096, 6);
        long now = 1;
        for (int i = 0; i < 30_000; i++) {
            long frame = 5_000_000 + (p.workers() > 2 ? 1_000_000 : 0);
            p.frame(now += frame, frame, 0, true);
        }
        int w = Math.max(p.workers(), 1);
        assertTrue(w <= 3, w + " workers");
        LandPace free = new LandPace(3, 2, 4096, 4096, 6);
        int most = 0;
        for (int i = 0; i < 30_000; i++) {
            free.frame(now += 5_000_000, 5_000_000, 0, true);
            most = Math.max(most, free.workers());
        }
        assertEquals(6, most);
    }

    // ---- memory, disk and what was seen

    private static long ground(int y) {
        return LandColumn.of(LandColumn.GROUND, y, y, 0x808080, 0, false);
    }

    @Test
    void piecesSurviveTheDisk(@TempDir Path folder) throws IOException {
        long[] c = new long[LandKey.COLUMNS];
        Random r = new Random(7);
        for (int i = 0; i < c.length; i++) c[i] = r.nextLong();
        assertArrayEquals(c, LandCode.unpack(LandCode.pack(c)));
        LandFiles f = new LandFiles(folder);
        long key = LandKey.of(2, -17, 40);
        assertNull(f.read(key));
        f.write(key, c);
        f.save();
        assertArrayEquals(c, new LandFiles(folder).read(key));
        assertNull(new LandFiles(folder).read(LandKey.of(2, -18, 40)));
        assertThrows(IOException.class, () -> LandCode.unpack(new byte[]{1, 2, 3}));
        LandFiles.trim(folder, 0);
        assertNull(new LandFiles(folder).read(key));
    }

    @Test
    void whatWasSeenWinsAndReachesTheHorizon(@TempDir Path folder) {
        LandStore s = new LandStore(new LandFiles(folder), 64);
        LandStore.Maker seed = (key, c) -> {
            for (int i = 0; i < c.length; i++) if (c[i] == 0) c[i] = ground(50);
        };
        long key = LandKey.of(0, 0, 0);
        assertEquals(50, LandColumn.top(s.columns(key, seed)[0]));
        long[] chunk = new long[256];
        Arrays.fill(chunk, ground(100));
        Set<Long> changed = new HashSet<>();
        s.seen(1, 0, chunk, changed::add);
        assertTrue(changed.contains(key) && changed.contains(LandKey.of(0, 1, 0)));
        long[] c = s.columns(key, seed);
        assertEquals(50, LandColumn.top(c[0]));
        assertEquals(100, LandColumn.top(c[16]));
        assertEquals(50, LandColumn.top(c[16 * N + 16]));
        changed.clear();
        s.lift(changed::add);
        assertTrue(changed.contains(LandKey.of(3, 0, 0)));
        long[] up = s.columns(LandKey.of(1, 0, 0), seed);
        assertEquals(100, LandColumn.top(up[8]));
        assertEquals(50, LandColumn.top(up[7]));
        changed.clear();
        s.seen(1, 0, chunk, changed::add);
        assertTrue(changed.isEmpty(), "nothing new");
        assertArrayEquals(new int[]{256, 256}, s.compare(1, 0, chunk));
        assertArrayEquals(new int[]{0, 0}, s.compare(0, 0, chunk));
        long[] other = new long[256];
        Arrays.fill(other, ground(70));
        assertArrayEquals(new int[]{256, 0}, s.compare(1, 0, other), "another world");
        s.save();
        LandStore again = new LandStore(new LandFiles(folder), 64);
        assertEquals(100, LandColumn.top(again.columns(key, LandStore.NONE)[16]));
        assertEquals(RIM * RIM, again.withRim(key, LandStore.NONE).length);
    }

    @Test
    void theRimIsTheNeighboursEdge(@TempDir Path folder) {
        LandStore s = new LandStore(new LandFiles(folder), 64);
        LandStore.Maker places = (key, c) -> {
            for (int i = 0; i < c.length; i++) c[i] = ground((LandKey.x(key) * N + i % N) * 3 + LandKey.z(key) * N + i / N);
        };
        long[] r = s.withRim(LandKey.of(0, 2, 3), places);
        for (int z = 0; z < N; z++) {
            for (int x = -1; x <= N; x++) assertEquals((2 * N + x) * 3 + 3 * N + z, LandColumn.top(r[(z + 1) * RIM + x + 1]));
        }
        for (int x = 0; x < N; x++) {
            assertEquals((2 * N + x) * 3 + 3 * N - 1, LandColumn.top(r[x + 1]));
            assertEquals((2 * N + x) * 3 + 4 * N, LandColumn.top(r[(RIM - 1) * RIM + x + 1]));
        }
    }

    // ---- land from the seed

    @Test
    void theSurfaceIsFoundFromAnyStart() {
        for (int top = -40; top < 250; top += 7) {
            int t = top;
            LandSeed.Density d = (x, y, z) -> t - y; // solid below t
            for (int near : new int[]{LandGround.NONE, top - 60, top, top + 90}) assertEquals(top, LandSeed.surface(d, 0, 0, -64, 320, near), "top " + top + " near " + near);
        }
        assertEquals(LandGround.NONE, LandSeed.surface((x, y, z) -> -1, 0, 0, 0, 256, LandGround.NONE));
        // A hollow mountain: its roof is the surface.
        assertEquals(200, LandSeed.surface((x, y, z) -> y < 200 && (y < 60 || y > 120) ? 200 - y : -1, 0, 0, -64, 320, LandGround.NONE));
    }

    @Test
    void computedPiecesFitTogether() {
        LandLook looks = new LandLook(Path.of("does", "not", "exist"), false);
        LandSeed seed = new LandSeed(() -> new LandGround() {
            @Override
            public int height(int x, int z, int near) {
                return 70 + Math.floorDiv(x, 16) % 5;
            }

            @Override
            public Climate climate(int x, int y, int z) {
                return new Climate("minecraft:plains", 0x5A8040, 0x3F76E4, false, false);
            }

            @Override
            public int sea() {
                return 63;
            }
        }, looks);
        for (int level = 0; level < 6; level++) {
            long[] c = new long[LandKey.COLUMNS];
            c[5] = LandColumn.markSeen(ground(99));
            seed.fill(LandKey.of(level, 1, -1), c);
            for (long v : c) assertTrue(LandColumn.known(v));
            assertEquals(99, LandColumn.top(c[5]));
            assertTrue(LandColumn.grassy(c[0]));
        }
        assertEquals(LandColumn.WATER, LandColumn.kind(LandPaint.column(0, 0, 0, 50, 63, 0x3F76E4, false, false, null, 0x808080)));
        assertEquals(63, LandColumn.top(LandPaint.column(0, 0, 0, 50, 63, 0x3F76E4, false, false, null, 0x808080)));
    }

    @Test
    void forestsAreAsDenseAsTheyWereSeen() {
        for (double share : new double[]{.1, .4, .8}) {
            for (int level : new int[]{0, 1, 2, 3}) {
                int trees = 0;
                for (int z = 0; z < 300; z++) for (int x = 0; x < 300; x++) if (LandTree.column(level, x << level, z << level, 70, (u, v) -> 70, share, 7, LandTree.OAK, 0x305020) != 0) trees++;
                assertEquals(share, trees / 90_000.0, level < 3 ? .1 : .25, "level " + level);
            }
        }
    }

    /** Snow lies on top of a tree, its sides are leaves. Mixed into one colour (before 0.6.0) a snowy wood was a field of pale green pillars. */
    @Test
    void snowLiesOnTopOfTrees() {
        int leaves = 0x283F28;
        LandLook.Biome taiga = new LandLook.Biome(9000, 82, 104, 74, 1, .95, 8, 0x28, 0x3F, 0x28);
        for (boolean snow : new boolean[]{true, false}) {
            int trees = 0;
            for (int x = 0; x < 200; x++) {
                long c = LandPaint.column(0, x, 7, 120, 63, 0x3F76E4, false, snow, taiga, 0x808080);
                if (LandColumn.kind(c) != LandColumn.TREE) continue;
                trees++;
                for (int s = 0; s < 24; s += 8) assertEquals(leaves >> s & 255, LandColumn.rgb(c) >> s & 255, 4);
                assertEquals(snow, LandColumn.capped(c));
            }
            assertTrue(trees > 20);
        }
        long tree = LandColumn.markSeen(LandColumn.of(LandColumn.TREE, 130, 80, leaves, 0, false)), ground = LandColumn.markSeen(LandColumn.of(LandColumn.GROUND, 80, 80, 0xF4F8F8, 0, true));
        for (int level = 0; level <= 6; level++) {
            long[] c = new long[RIM * RIM];
            for (int i = 0; i < c.length; i++) c[i] = i % RIM < 17 ? LandColumn.markCapped(tree) : ground;
            LandVertices.Both b = LandVertices.make(new LandMesher().mesh(LandKey.of(level, 0, 0), c), false, 15, new int[16], true);
            int white = 0xF8, dark = leaves >> 8 & 255, top = 0, side = 255;
            for (int v = 0; v < b.solid().count(); v++) {
                int green = b.solid().data().get(v * 16 + 9) & 255, way = b.solid().data().get(v * 16 + 13);
                if (b.solid().data().getShort(v * 16 + 2) - 2048 <= 82) continue;
                if (way == 1) top = Math.max(top, green);
                else if (way > 1) side = Math.min(side, green);
            }
            b.free();
            assertTrue(top > (level < 3 ? white * 6 / 10 : white * 2 / 5), "level " + level + ": the top is white, " + top + " of " + white);
            assertTrue(side < dark + (white - dark) / 4, "level " + level + ": the side is dark, " + side);
        }
    }

    @Test
    void mergedTreesKeepTheirSnow() {
        long bare = LandColumn.of(LandColumn.TREE, 90, 80, 0x283F28, 0, false), snow = LandColumn.markCapped(bare);
        assertTrue(LandColumn.capped(LandColumn.merge(snow, snow, snow, bare)));
        assertTrue(LandColumn.capped(LandColumn.merge(bare, snow, snow, bare)));
        assertFalse(LandColumn.capped(LandColumn.merge(bare, bare, snow, bare)));
        long ground = LandColumn.markDrift(LandColumn.of(LandColumn.GROUND, 80, 80, 0xF4F8F8, 0, true));
        long both = LandColumn.merge(bare, bare, bare, ground);
        assertEquals(LandColumn.TREE, LandColumn.kind(both));
        assertFalse(LandColumn.capped(both), "snow on the ground is none on the tree");
    }

    /** What older versions have stored: the snow is taken out of the leaves again, and nothing else is touched. */
    @Test
    void oldSnowyTreesAreTakenApart() {
        for (int leaves : new int[]{0x283F28, 0x36462A, 0x203018}) {
            int mixed = LandPaint.mix(leaves, 0xF4F8F8, .45);
            long old = LandColumn.markSeen(LandColumn.of(LandColumn.TREE, 90, 80, mixed, 3, false)), c = LandColumn.uncover(old);
            assertTrue(LandColumn.capped(c) && LandColumn.seen(c));
            assertEquals(90, LandColumn.top(c));
            assertEquals(80, LandColumn.ground(c));
            assertEquals(3, LandColumn.light(c));
            for (int s = 0; s < 24; s += 8) assertEquals(leaves >> s & 255, LandColumn.rgb(c) >> s & 255, 9);
            assertEquals(c, LandColumn.uncover(c), "once");
        }
        // birch, oak, dark oak, jungle, cherry, pale oak, flowering azalea
        for (int leaves : new int[]{0x364523, 0x3A5E1F, 0x2C5418, 0x30640F, 0xE5ADC2, 0x626660, 0x6A7A3C}) {
            long c = LandColumn.of(LandColumn.TREE, 90, 80, leaves, 0, false);
            assertEquals(c, LandColumn.uncover(c), Integer.toHexString(leaves));
        }
        long snow = LandColumn.of(LandColumn.GROUND, 80, 80, 0xF4F8F8, 0, true);
        assertEquals(snow, LandColumn.uncover(snow));
    }

    @Test
    void biomesLookLikeTheyWereSeen(@TempDir Path folder) {
        LandLook l = new LandLook(folder.resolve("biomes.txt"), false);
        long[] c = new long[256];
        String[] names = new String[256];
        Arrays.fill(names, "mod:red_forest");
        for (int i = 0; i < 256; i++) c[i] = i < 64 ? LandColumn.of(LandColumn.TREE, 80, 70, 0xFF0000, 0, false) : LandColumn.of(LandColumn.GROUND, 70, 70, 0x00FF00, 0, true);
        assertNull(l.of("mod:red_forest"));
        for (int i = 0; i < 4; i++) l.learn(c, names);
        l.save();
        LandLook.Biome b = new LandLook(folder.resolve("biomes.txt"), false).of("mod:red_forest");
        assertEquals(.25, b.trees(), 1e-4);
        assertEquals(10, b.height(), 1e-4);
        assertEquals(0x00FF00, b.ground());
        assertEquals(0xFF0000, b.tree());
        assertEquals(1, b.grassy(), 1e-4);
    }

    @Test
    void theTableStandsInUntilABiomeWasSeen(@TempDir Path folder) {
        List<String> table = List.of("version 1", "block minecraft:stone 7F7F7F", "minecraft:grove 9000 240 248 248 0 0.4 9 40 80 40", "minecraft:plains 9000 90 128 64 1 0 0 0 0 0");
        Path file = folder.resolve("biomes.txt");
        LandLook l = new LandLook(file, true, table);
        assertEquals(.4, l.of("minecraft:grove").trees(), 1e-6);
        assertNull(l.of("mod:grove"));
        // Seen, it is refined: eight chunks count as much as the table.
        long[] c = new long[256];
        String[] names = new String[256];
        Arrays.fill(names, "minecraft:grove");
        Arrays.fill(c, LandColumn.of(LandColumn.GROUND, 70, 70, 0x000000, 0, false));
        assertFalse(l.learn(c, names), "it was known");
        for (int i = 0; i < 7; i++) l.learn(c, names);
        assertEquals(.2, l.of("minecraft:grove").trees(), 1e-6);
        Arrays.fill(names, "mod:grove");
        assertTrue(l.learn(c, names), "now it is known");
        l.save();
        // The player's file has what was seen, not the table, and wins over it.
        LandLook again = new LandLook(file, true, table);
        assertEquals(.2, again.of("minecraft:grove").trees(), 1e-4);
        assertEquals(1, again.of("minecraft:plains").grassy(), 1e-6);
        assertNull(new LandLook(file, false, table).of("minecraft:plains"));
        assertTrue(new LandLook(file, false, table).of("minecraft:grove") != null);
        // Other textures: the table does not count.
        assertFalse(again.check(b -> -1));
        assertTrue(again.own());
        assertTrue(again.check(b -> 0x7E807F) && again.own());
        assertTrue(again.check(b -> 0x9F7F7F) && !again.own());
        assertNull(again.of("minecraft:plains"));
    }

    @Test
    void gentleSlopesAreGreenerThanCliffs() {
        for (int level : new int[]{0, 2}) {
            int[] colours = new int[2];
            for (int steep = 0; steep < 2; steep++) {
                long[] c = new long[RIM * RIM];
                int low = 70 - (steep == 0 ? 1 << level : 4 << level);
                for (int i = 0; i < c.length; i++) c[i] = LandColumn.of(LandColumn.GROUND, i % RIM < 17 ? 70 : low, i % RIM < 17 ? 70 : low, 0x4E6D41, 0, true);
                LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, 0, 0), c);
                Set<Integer> seen = new HashSet<>();
                for (int i = m.starts()[4]; i < m.starts()[5]; i++) if (i % LandMesher.PAGE != 0) seen.add(side(m, i));
                assertEquals(1, seen.size(), "one colour, so the sides join");
                colours[steep] = seen.iterator().next();
            }
            int green0 = (colours[0] >> 5 & 63) * 2 - (colours[0] >> 11 & 31) * 4, green1 = (colours[1] >> 5 & 63) * 2 - (colours[1] >> 11 & 31) * 4;
            assertTrue(green0 > green1 + 10, "level " + level + ": " + green0 + " and " + green1);
            // In the snow a gentle side is as bare as one that is a little too steep for grass before its steps, and shows no stone yet.
            Set<Integer> snow = new HashSet<>();
            for (int low : new int[]{70 - (1 << level), 70 - (1 << level) - level / 2}) {
                long[] c = new long[RIM * RIM];
                for (int i = 0; i < c.length; i++) c[i] = LandColumn.of(LandColumn.GROUND, i % RIM < 17 ? 70 : low, i % RIM < 17 ? 70 : low, 0xF4F8F8, 0, true);
                LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, 0, 0), c);
                for (int i = m.starts()[4]; i < m.starts()[5]; i++) if (i % LandMesher.PAGE != 0) snow.add(side(m, i));
            }
            assertEquals(1, snow.size());
        }
    }

    @Test
    void nobodyLooksIntoTheLandBelowACrown() {
        // A wood of equal height on flat ground: between two chunks there is no step, but the crown has a side there and the ground goes on below its edge.
        for (int level = 0; level <= LandView.CUT_LEVEL; level++) {
            long[] c = new long[RIM * RIM];
            Arrays.fill(c, LandColumn.tree(80, 70, 6, 0x283F28, 0, LandTree.SPRUCE, false));
            LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, 0, 0), c);
            int crowns = 0, floors = 0;
            for (int i = m.starts()[LandMesher.BORDERS]; i < m.count(); i++) {
                if (i % LandMesher.PAGE == 0) continue;
                int a = m.slots()[2 * i], b = m.slots()[2 * i + 1], top = LandMesher.top(b), low = top - LandMesher.drop(a, b);
                if (top == 80) crowns++;
                else assertEquals(70, top);
                if (top == 80 && level <= LandMesher.SHAPES) assertEquals(76, low);
                else assertTrue(low < 70, "level " + level + ": down to " + low);
                if (low < 70) floors++;
            }
            int sides = 4 * (N / (16 >> level)) * (N / (16 >> level));
            assertEquals(sides, crowns, "one for every side of every chunk");
            assertEquals(sides, floors);
        }
    }

    // ---- what the game draws itself

    @Test
    void theMaskCoversWholePiecesOnly() {
        LandMask m = new LandMask();
        for (int z = -4; z < 0; z++) for (int x = 124; x < 128; x++) m.set(x, z, true);
        assertTrue(m.covers(LandKey.of(1, 31, -1), 120, 0));
        assertTrue(m.covers(LandKey.of(0, 62, -1), 120, 0));
        assertFalse(m.covers(LandKey.of(2, 15, -1), 120, 0));
        assertFalse(m.covers(LandKey.of(1, 31, -1), 0, 0), "too far away for a table that repeats");
        m.set(125, -2, false);
        assertFalse(m.covers(LandKey.of(1, 31, -1), 120, 0));
        // For a shader pack only what is close is left out; the table for the graphics card says the same.
        m.set(125, -2, true);
        m.eye(120, 0, 5);
        assertTrue(m.hides(124, -1) && !m.hides(126, -1) && m.get(126, -1));
        assertFalse(m.covers(LandKey.of(1, 31, -1), 120, 0));
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(LandMask.BYTES).order(java.nio.ByteOrder.nativeOrder());
        m.write(b);
        for (int z = -8; z < 8; z++) for (int x = 110; x < 135; x++) assertEquals(m.hides(x, z), (b.getInt(((z & 255) * 8 + ((x & 255) >> 5)) * 4) >>> (x & 31) & 1) != 0);
        m.eye(0, 0, Integer.MAX_VALUE);
        assertTrue(m.covers(LandKey.of(1, 31, -1), 120, 0));
        m.set(125, -2, false);
        int v = m.version();
        m.set(125, -2, false);
        assertEquals(v, m.version());
    }

    @Test
    void runsThatTouchAreOneDraw() {
        LandList l = new LandList();
        l.add(0, 10);
        l.add(10, 64);
        l.add(100, 100 + LandList.MOST + 5);
        assertEquals(3, l.size);
        assertEquals(64, l.count[0]);
        assertEquals(LandList.MOST, l.count[1]);
        assertEquals(5, l.count[2]);
        assertEquals(64 + LandList.MOST + 5, l.rectangles);
    }

    // ---- corners for shader packs

    /** Seen through the water of a real chunk the walls below the edge were light and dark bars, one for every column of a bumpy ground. */
    @Test
    void wallsBelowWaterAreNoBars() {
        long[] c = new long[RIM * RIM];
        for (int z = 0; z < RIM; z++) for (int x = 0; x < RIM; x++) c[z * RIM + x] = LandColumn.water(63, 63 - ((x + z) % 4 < 2 ? 3 : 14), 0x3F76E4, 0, (x + z) % 5 == 0 ? 0 : 1);
        for (int level = 0; level <= 2; level++) {
            LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, 0, 0), c);
            for (int way = 0; way < 4; way++) for (int group : new int[]{LandMesher.SKIRTS, LandMesher.BORDERS}) {
                Map<Integer, int[]> lines = new HashMap<>();
                for (int i = m.starts()[group + way]; i < m.starts()[group + way + 1]; i++) {
                    if (i % LandMesher.PAGE == 0) continue;
                    int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], x = a & 31, z = a >>> 5 & 31, along = way < 2 ? x : z;
                    assertEquals(LandMesher.BELOW, a >>> 20 & 7);
                    int own = way < 2 ? a >>> 27 & 15 : 0;
                    if (way < 2) assertEquals(LandMesher.light((x + 1 + z + 1) % 4 < 2 ? 3 : 14), own); // shader packs put the real ground there
assertEquals(1, b >>> 29, "one kind of ground is the most everywhere");
                    int second = b >>> 14 & 3 | (b >>> 28 & 1) << 2;
                    assertTrue((level == 2 || second >= 1 && second <= 6) && (second == 0 || (a >>> 17 & 7) == 0), "about a fifth is of the other kind: " + second);
                    int[] line = lines.computeIfAbsent(way < 2 ? z : x, k -> new int[N]);
                    for (int k = 0; k <= (a >>> 10 & 31); k++) line[along + k] = b >>> 8 & 63;
                }
                assertFalse(lines.isEmpty());
int most = level == 2 ? 4 : 3; // in quarters of a block
                for (int[] line : lines.values()) for (int k = 1; k < N; k++) assertTrue(line[k] > 0 && Math.abs(line[k] - line[k - 1]) <= most, level + ": " + Arrays.toString(line));
            }
        }
    }

    @Test
    void waterSaysHowDeepItIsAndHasAGroundBesideRealChunks() {
        long[] c = new long[RIM * RIM];
        Arrays.fill(c, LandColumn.water(63, 40, 0x3F76E4, 0, 1));
        LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(1, 3, -2), c);
        int tops = 0;
        int[] below = new int[4];
        for (int i = 0; i < m.count(); i++) {
            if (i % LandMesher.PAGE == 0) continue;
            int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], side = a >>> 20 & 7;
            boolean skirt = i >= m.starts()[LandMesher.SKIRTS] && i < m.starts()[LandMesher.BORDERS];
            // Never the colour of water: a skirt is seen through the water of a real chunk.
            assertTrue(side >= LandMesher.SURFACE);
            assertEquals(skirt ? 62 : 63, LandMesher.top(b));
            assertEquals(1, b >>> 29);
            assertEquals(15, a >>> 27 & 15);
            if (side == LandMesher.SURFACE) {
                tops += ((a >>> 10 & 31) + 1) * ((a >>> 15 & 31) + 1);
                assertEquals(LandMesher.pack565(0x3F76E4), b & 0xFFFF);
                assertTrue(i < m.starts()[1]);
            } else {
                assertEquals(LandMesher.BELOW, side);
                int way = a >>> 15 & 3;
                if (skirt) {
                    assertTrue(i >= m.starts()[LandMesher.SKIRTS + way] && i < m.starts()[LandMesher.SKIRTS + 1 + way]);
                    continue;
                }
                assertTrue(i >= m.starts()[LandMesher.BORDERS + way] && i < m.starts()[LandMesher.BORDERS + 1 + way]);
                assertEquals(47, b & 255);
                int at = way < 2 ? a >>> 5 & 31 : a & 31;
                assertEquals((way & 1) == 0 ? 0 : 7, at & 7);
                below[way] += (a >>> 10 & 31) + 1;
            }
        }
        assertEquals(N * N, tops);
        for (int way = 0; way < 4; way++) assertEquals(4 * N, below[way]);
        // The shore hides what is below: no wall towards higher ground, and one from the ground down into the water.
        for (int i = 0; i < c.length; i++) if (i % RIM >= 17) c[i] = LandColumn.of(LandColumn.GROUND, 70, 70, 0x808080, 0, false);
        m = new LandMesher().mesh(LandKey.of(0, 0, 0), c);
        for (int i = m.starts()[LandMesher.BORDERS]; i < m.count(); i++) {
            if (i % LandMesher.PAGE == 0) continue;
            int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], side = a >>> 20 & 7, x = a & 31;
            if (side == LandMesher.BELOW && (a >>> 15 & 3) == 3) assertTrue(x != 15);
            if (side == LandMesher.BELOW && (a >>> 15 & 3) == 2 && x == 16) assertEquals(63, LandMesher.top(b));
        }
        for (int bed = 0; bed < LandPaint.BEDS.length; bed++) assertEquals(bed, LandPaint.bed(LandPaint.BEDS[bed]));
        long sea = LandColumn.water(63, 40, 0x3F76E4, 3, 5);
        assertEquals(5, LandColumn.bed(LandColumn.merge(sea, sea, LandColumn.water(63, 30, 0x3F76E4, 3, 5), sea)));
        assertEquals(5, LandColumn.bed(sea));
        assertEquals(0x3F76E4, LandColumn.rgb(sea));
    }

    @Test
    void aShaderPackGetsTheSameLandChunkByChunk() {
        long[] c = hills(9, 3);
        for (int i = 0; i < c.length; i++) if (i % 5 == 0) c[i] = LandColumn.water(63, i % 3 == 0 ? 60 : 40, 0x3355AA, 0, 1);
        for (int level : new int[]{0, 2, 5}) {
            LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, 2, -3), c);
            LandVertices.Both b = LandVertices.make(m, false, 15, new int[16], true);
            int side = LandVertices.chunks(level), quads = 0, lakes = 0, shallow = 0;
            for (int i = 0; i < m.starts()[LandMesher.BORDERS]; i++) {
                if (i % LandMesher.PAGE == 0 || (m.slots()[i * 2] >>> 20 & 7) == LandMesher.BELOW) continue; // only between levels of detail, where a pack has a floor on both sides
                quads++;
                if ((m.slots()[i * 2] >>> 20 & 7) != LandMesher.SURFACE) continue;
                lakes++;
                if ((m.slots()[i * 2] >>> 27 & 15) < LandMesher.DEEP) shallow++;
            }
            int walls = 0;
            for (int i = m.starts()[LandMesher.BORDERS]; i < m.count(); i++) if (i % LandMesher.PAGE != 0) walls++;
            assertEquals(level < 5, walls > 0);
            assertTrue(shallow > 0 && shallow < lakes);
            assertEquals((quads + 4 * shallow + walls) * 4, b.solid().count()); // ground hangs down on four sides of a shallow floor
            assertEquals(walls > 0, b.solid().edges() != null);
            if (walls > 0) wallsBesideRealChunks(b.solid(), side);
            assertEquals(lakes * 4, b.water().count());
            for (LandVertices.Part p : List.of(b.solid(), b.water())) {
                assertEquals(p.edges() == null ? p.count() : p.edges()[0], p.starts()[side * side]);
                for (int cell = 0; cell < side * side; cell++) {
                    for (int v = p.starts()[cell]; v < p.starts()[cell + 1]; v += 4) {
                        int least = Integer.MAX_VALUE, leastZ = Integer.MAX_VALUE;
                        for (int k = 0; k < 4; k++) {
                            least = Math.min(least, p.data().getShort((v + k) * 16) & 0xFFFF);
                            leastZ = Math.min(leastZ, p.data().getShort((v + k) * 16 + 4) & 0xFFFF);
                        }
                        // East and south walls stand on the far edge of their column.
                        int kind = p.data().get(v * 16 + 13);
                        if (side > 1) assertEquals(cell, (leastZ - (kind == 3 ? 1 << level : 0) >> 4) * side + (least - (kind == 5 ? 1 << level : 0) >> 4));
                        // The lakes here are 23 or 3 blocks deep: no light of the sky reaches the floor of the deep ones, and it lies no deeper than that.
                        int light = p.data().getShort(v * 16 + 6) & 0xF0, top = p.data().getShort(v * 16 + 2) - 2048;
                        boolean floor = p == b.solid() && p.data().get(v * 16 + 12) == LandKind.SAND;
                        if (!floor || kind != 1 && light != 12 << 4) assertEquals(15 << 4, light); // or what holds water up beside lower land, in daylight
                        else if (light == 0) assertEquals(63 - 15, top);
                        else {
                            assertEquals(12 << 4, light);
                            assertEquals(60, top);
                        }
                    }
                }
            }
            b.free();
        }
    }

    /** Every wall stands on the edge of its chunk that it is for, and hangs down from there. */
    private static void wallsBesideRealChunks(LandVertices.Part p, int side) {
        int n = side * side;
        assertEquals(p.count(), p.edges()[4 * n]);
        for (int s = 0; s < 4; s++) for (int cell = 0; cell < n; cell++) for (int v = p.edges()[s * n + cell]; v < p.edges()[s * n + cell + 1]; v += 4) {
            assertEquals(s + 2, p.data().get(v * 16 + 13));
            int top = p.data().getShort(v * 16 + 2), low = top;
            for (int k = 0; k < 4; k++) {
                int x = p.data().getShort((v + k) * 16) & 0xFFFF, z = p.data().getShort((v + k) * 16 + 4) & 0xFFFF, edge = s < 2 ? z : x, along = s < 2 ? x : z;
                assertEquals((s < 2 ? cell / side : cell % side) * 16 + (s % 2 == 1 ? 16 : 0), edge);
                assertTrue(along >= (s < 2 ? cell % side : cell / side) * 16 && along <= (s < 2 ? cell % side : cell / side) * 16 + 16);
                low = Math.min(low, p.data().getShort((v + k) * 16 + 2));
            }
            assertTrue(low <= top);
        }
    }

    /** How high each column of a finished piece is drawn, and the walls of one side: for each column along it the lowest place they reach, or its own height. */
    private static int[][] drawn(LandMesher.Mesh m, int side) {
        int n = LandKey.SIZE;
        int[] top = new int[n * n], low = new int[n];
        java.util.Arrays.fill(top, Integer.MIN_VALUE);
        for (int i = 0; i < m.starts()[1]; i++) {
            if (i % LandMesher.PAGE == 0) continue;
            int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], x = a & 31, z = a >>> 5 & 31, w = (a >>> 10 & 31) + 1, l = (a >>> 15 & 31) + 1;
            for (int dz = 0; dz < l; dz++) for (int dx = 0; dx < w; dx++) top[(z + dz) * n + x + dx] = LandMesher.top(b);
        }
        int line = side == 3 ? 0 : n - 1;
        for (int k = 0; k < n; k++) low[k] = top[k * n + line];
        for (int i = m.starts()[side]; i < m.starts()[side + 1]; i++) {
            if (i % LandMesher.PAGE == 0) continue;
            int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], x = a & 31, z = a >>> 5 & 31, w = (a >>> 10 & 31) + 1;
            if (x != line) continue;
            int drop = LandMesher.drop(a, b), lowest = LandMesher.top(b) - drop;
            for (int k = z; k < z + w; k++) low[k] = Math.min(low[k], lowest);
        }
        return new int[][]{top, low};
    }

    @Test
    void noHoleBetweenTwoPiecesWhereALoneColumnIsLowered() {
        int n = LandKey.SIZE, rim = LandMesher.RIM;
        for (int seed = 0; seed < 200; seed++) {
            java.util.Random r = new java.util.Random(seed);
            int[][] height = new int[rim][2 * n + 2]; // two pieces side by side with their rim
            for (int[] row : height) for (int x = 0; x < row.length; x++) row[x] = 64 + r.nextInt(3) + (r.nextInt(9) == 0 ? 4 + r.nextInt(24) : 0);
            LandMesher.Mesh[] m = new LandMesher.Mesh[2];
            for (int p = 0; p < 2; p++) {
                long[] c = new long[rim * rim];
                for (int z = 0; z < rim; z++) for (int x = 0; x < rim; x++) c[z * rim + x] = LandColumn.of(LandColumn.GROUND, height[z][p * n + x], 50, 0x7A9A50, 0, true);
                m[p] = new LandMesher().mesh(LandKey.of(0, p, 0), c);
            }
            int[][] west = drawn(m[0], 4), east = drawn(m[1], 3);
            for (int z = 0; z < n; z++) {
                int a = west[0][z * n + n - 1], b = east[0][z * n];
                if (a > b) assertTrue(west[1][z] <= b, "seed " + seed + " row " + z + ": " + a + " beside " + b + ", the wall ends at " + west[1][z]);
                if (b > a) assertTrue(east[1][z] <= a, "seed " + seed + " row " + z + ": " + b + " beside " + a + ", the wall ends at " + east[1][z]);
            }
        }
    }

    @Test
    void chunksFarAwayAreForgotten() {
        java.util.Random r = new java.util.Random(7);
        for (int[] eye : new int[][]{{0, 0}, {-3, 200}, {1000, -777}, {-129, 127}}) {
            LandMask m = new LandMask();
            java.util.Set<Long> on = new java.util.HashSet<>();
            for (int i = 0; i < 3000; i++) {
                int dx = r.nextInt(241) - 120, dz = r.nextInt(241) - 120;
                m.set(eye[0] + dx, eye[1] + dz, true);
                if (Math.max(Math.abs(dx), Math.abs(dz)) <= 12) on.add(LandKey.of(0, eye[0] + dx, eye[1] + dz));
            }
            m.keep(eye[0], eye[1], 12);
            for (int dz = -120; dz <= 120; dz++) for (int dx = -120; dx <= 120; dx++)
                assertEquals(on.contains(LandKey.of(0, eye[0] + dx, eye[1] + dz)), m.get(eye[0] + dx, eye[1] + dz));
            int v = m.version();
            m.keep(eye[0], eye[1], 12);
            assertEquals(v, m.version());
        }
    }

    @Test
    void materialsAreTheOnesPacksKnow() {
        assertEquals(LandKind.WATER, LandKind.of(LandColumn.of(LandColumn.WATER, 63, 50, 0x3355AA, 0, false)));
        assertEquals(LandKind.LEAVES, LandKind.of(LandColumn.of(LandColumn.TREE, 80, 70, 0x305020, 0, false)));
        assertEquals(LandKind.SNOW, LandKind.of(LandColumn.of(LandColumn.GROUND, 80, 80, 0xF4F8F8, 0, true)));
        assertEquals(LandKind.GRASS, LandKind.of(LandColumn.of(LandColumn.GROUND, 80, 80, 0x5A8040, 0, true)));
        assertEquals(LandKind.SAND, LandKind.of(LandColumn.of(LandColumn.GROUND, 80, 80, 0xDBCFA3, 0, false)));
        assertEquals(LandKind.STONE, LandKind.of(LandColumn.of(LandColumn.GROUND, 80, 80, 0x828282, 0, false)));
        assertEquals(LandKind.ILLUMINATED, LandKind.of(LandColumn.of(LandColumn.GROUND, 80, 80, 0x828282, 14, false)));
    }

    /** The box the game sorts sections into (LandBoxMixin): as tall as the world, and never smaller than the game wants it. */
    @Test
    void theBoxHoldsTheWorld() {
        for (int world : new int[]{16, 24, 32, 127}) {
            for (int r = 2; r <= 32; r++) {
                int box = LandDown.box(r, world), side = Integer.highestOneBit(2 * box) * 2;
                assertTrue(box >= r && side >= world && side >= 2 * r + 1);
                if (box > r) assertTrue(Integer.highestOneBit(2 * box - 2) * 2 < world);
            }
        }
        assertEquals(10, LandDown.box(10, 24));
        assertEquals(8, LandDown.box(3, 24));
        assertTrue(LandDown.seen(10, 0, 10) && LandDown.seen(0, -10, 10) && !LandDown.seen(11, 0, 10) && !LandDown.seen(10, 10, 10));
    }

    /** The land turns coarser while the coarser pieces are not made yet: every bit of land that was there is still there, in one level or another. */
    @Test
    void coarserLandNeverLeavesAHole() {
        for (int gone = 0; gone < 40; gone++) {
            Set<Long> there = new java.util.HashSet<>();
            LandView.Eye near = new LandView.Eye(8, 100, 8, 1, 0, 160, 1024, 200, 0), far = new LandView.Eye(8, 100, 8, 1, 0, 40, 1024 >> gone % 2, 200, 0);
            for (long key : LandView.choose(near, k -> true).draw()) there.add(key);
            java.util.Random r = new java.util.Random(gone);
            for (long key : LandView.choose(far, k -> true).draw()) if (r.nextInt(4) == 0) there.add(key);
            LandView.Choice c = LandView.choose(far, there::contains);
            Set<Long> cells = new java.util.HashSet<>();
            for (long key : c.draw()) {
                int side = 1 << LandKey.level(key);
                for (int z = 0; z < side; z++) for (int x = 0; x < side; x++) cells.add(LandKey.of(0, LandKey.x(key) * side + x, LandKey.z(key) * side + z));
            }
            for (int z = -10; z < 10; z++) for (int x = -10; x < 10; x++) assertTrue(cells.contains(LandKey.of(0, x, z)), "hole at " + x + ", " + z);
        }
    }

    /** Ice on a lake is darker than its picture, because one looks through it into the water. Spikes and glaciers are of another ice, which stays as it is. */
    @Test
    void iceOnWaterIsAsDarkAsUpClose() {
        int near = LandPaint.onWater(LandPaint.ICE);
        int[] seen = {109, 136, 200};   // in the game, at noon, over deep water
        for (int i = 0; i < 3; i++) assertEquals(seen[i], near >> 16 - 8 * i & 255, 3);
        assertTrue(LandPaint.frozen(LandPaint.ICE));
        assertTrue(LandPaint.frozen(0x91B7FE), "as the picture's own mean has it");
        for (int other : new int[]{0x8DB4FA, 0x74A7FD, LandPaint.SNOW, 0x7E7E7E, near}) assertFalse(LandPaint.frozen(other), Integer.toHexString(other));
    }

    /** #17: the outer islands of the End were gone for everybody who stood lower than about the height of a small island in between. Its piece counted as a wall, with all the nothing around it. */
    @Test
    void anIslandIsNoWallForWhatLiesBehindIt() {
        int n = LandKey.SIZE, rim = n + 2;
        long[] island = new long[rim * rim], land = new long[rim * rim];
        for (int z = 0; z < rim; z++) for (int x = 0; x < rim; x++) {
            land[z * rim + x] = LandColumn.of(LandColumn.GROUND, 90, 90, 0xDDDFA5, 0, false);
            if (Math.hypot(x - rim / 2., z - rim / 2.) < n / 4.) island[z * rim + x] = land[z * rim + x];
        }
        for (boolean whole : new boolean[]{true, false}) {
            LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(2, 1, 0), whole ? land : island);
            LandHorizon h = new LandHorizon(0, 78, 64);
            double width = n << 2;
            assertTrue(h.sees(width, 0, width, m.wall(), m.high()));
            assertTrue(m.low() > 60, "its own height stays, for what is in view");
            assertEquals(!whole, h.sees(4000, 0, width, 60, 85), whole ? "a wall of land hides it" : "one looks past an island");
        }
    }

    /** #17: in the End nothing stands at the edge of the real chunks, so nobody lower than the surface saw the outer islands. */
    @Test
    void oneLooksPastTheEdgeWhereThereIsNothing() {
        assertEquals(LandWindow.ALL, LandWindow.empty(5, -7, 170, (x, z) -> true));
        assertEquals(0, LandWindow.empty(5, -7, 170, (x, z) -> false));
        long east = LandWindow.wider(LandWindow.empty(0, 0, 170, (x, z) -> x > 0 && Math.abs(z) < 60));
        assertTrue((east & LandWindow.over(990, -10, 1010, 10)) != 0, "an island in the east");
        assertEquals(0, east & LandWindow.over(-1010, -10, -990, 10), "none in the west, where land stands at the edge");
    }
}
