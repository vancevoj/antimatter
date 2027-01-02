package rip.antimatter.land;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Trees of distant land: crowns that hang in the air, trunks, and the ground that goes on below. */
class LandTreeTest {
    private static final int N = LandKey.SIZE, RIM = LandMesher.RIM;
    private static final LandLook.Biome WOOD = new LandLook.Biome(9000, 72, 112, 53, 1, .48, 5.7, 0x2B, 0x4E, 0x18), LONELY = new LandLook.Biome(9000, 72, 112, 53, 1, .03, 5.7, 0x2B, 0x4E, 0x18);

    @Test
    void aTreeKeepsItsShape() {
        for (int gap : new int[]{0, 1, 7, 8, 40, 63}) {
            for (int tree = 0; tree < LandTree.KINDS; tree++) {
                for (int k = 0; k < 4; k++) {
                    long c = LandColumn.tree(120, 50, gap, 0x283F28, 9, tree, (k & 1) != 0);
                    if ((k & 2) != 0) c = LandColumn.markSeen(LandColumn.markCapped(c));
                    assertTrue(LandColumn.shaped(c));
                    assertEquals(gap, LandColumn.gap(c));
                    assertEquals(tree, LandColumn.tree(c));
                    assertEquals((k & 1) != 0, LandColumn.trunk(c));
                    assertEquals((k & 2) != 0, LandColumn.capped(c));
                    assertEquals(120, LandColumn.top(c));
                    assertEquals(50, LandColumn.ground(c));
                    assertEquals(9, LandColumn.light(c));
                    assertFalse(LandColumn.grassy(c), "that place says which tree it is");
                    assertEquals(c, LandColumn.uncover(c));
                    for (int s = 0; s < 24; s += 8) assertEquals(0x283F28 >> s & 255, LandColumn.rgb(c) >> s & 255, 4);
                    // What 0.6.1 and older read out of it: the same tree, as a height and a colour.
                    assertEquals(LandColumn.TREE, (int) (c >>> 54) & 7);
                    assertEquals(120, ((int) (c >>> 24) & 8191) - 2048);
                    assertEquals(50, ((int) (c >>> 37) & 8191) - 2048);
                    assertEquals((k & 2) != 0, (c >>> 59 & 1) != 0);
                    for (int s = 0; s < 24; s += 8) assertEquals(0x283F28 >> s & 255, (int) c >> s & 255, 8);
                }
            }
        }
        long plain = LandColumn.of(LandColumn.TREE, 90, 80, 0x283F28, 0, false);
        assertFalse(LandColumn.shaped(plain) || LandColumn.trunk(plain));
        assertEquals(0, LandColumn.gap(plain));
        assertEquals(0x283F28, LandColumn.rgb(plain));
    }

    @Test
    void treesAreKnownByName() {
        assertEquals(LandTree.SPRUCE, LandTree.named("minecraft:snowy_taiga"));
        assertEquals(LandTree.SPRUCE, LandTree.named("minecraft:grove"));
        assertEquals(LandTree.CHERRY, LandTree.named("minecraft:cherry_grove"));
        assertEquals(LandTree.MANGROVE, LandTree.named("minecraft:mangrove_swamp"));
        assertEquals(LandTree.DARK, LandTree.named("dark_oak_leaves"));
        assertEquals(LandTree.OAK, LandTree.named("oak_leaves"));
        assertEquals(LandTree.ACACIA, LandTree.named("minecraft:windswept_savanna"));
        assertEquals(-1, LandTree.named("somemod:glowing_leaves"));
        // The means of the table of biomes: needles, birch, oak, jungle, savanna, cherry.
        assertEquals(LandTree.SPRUCE, LandTree.coloured(0x283F28));
        assertEquals(LandTree.BIRCH, LandTree.coloured(0x364523));
        assertEquals(LandTree.OAK, LandTree.coloured(0x2B4E18));
        assertEquals(LandTree.JUNGLE, LandTree.coloured(0x165A05));
        assertEquals(LandTree.ACACIA, LandTree.coloured(0x524D13));
        assertEquals(LandTree.CHERRY, LandTree.coloured(0xBD8FA2));
    }

    /** A hillside with a wood, as it is computed from the seed. */
    private static long[] wood(int level, int px, int pz, LandLook.Biome look, int tree, int slope) {
        long[] c = new long[RIM * RIM];
        for (int i = 0; i < c.length; i++) {
            int x = (px * N + i % RIM - 1) << level, z = (pz * N + i / RIM - 1) << level;
            c[i] = LandPaint.column(level, x, z, ground(x, z, slope), 0, 0, false, false, look, 0, tree, (a, b) -> ground(a, b, slope));
        }
        return c;
    }

    private static int ground(int x, int z, int slope) {
        return 70 + Math.floorDiv(x * slope, 4) + Math.floorMod(z, 9) / 5;
    }

    @Test
    void crownsHangLevelOverSlopingGround() {
        for (int level = 0; level <= LandMesher.SHAPES; level++) {
            int trunks = 0, trees = 0;
            for (long v : wood(level, 3, -2, WOOD, LandTree.OAK, 2)) {
                if (LandColumn.kind(v) != LandColumn.TREE) continue;
                trees++;
                assertTrue(LandColumn.shaped(v));
                assertTrue(LandColumn.top(v) > LandColumn.ground(v) + LandColumn.gap(v), "there are leaves");
                if (!LandColumn.trunk(v)) continue;
                trunks++;
                assertTrue(LandColumn.gap(v) > 0, "air below the crown");
            }
            assertTrue(trunks > 8 && trees > 5 * trunks >> level, trunks + " trunks, " + trees + " columns of leaves");
        }
        // The same tree for every piece that shows it: what lies on the rim of one is the edge of the other.
        long[] west = wood(0, 0, 0, WOOD, LandTree.BIRCH, 1), east = wood(0, 1, 0, WOOD, LandTree.BIRCH, 1);
        for (int z = 0; z < RIM; z++) {
            assertEquals(west[z * RIM + RIM - 1], east[z * RIM + 1]);
            assertEquals(west[z * RIM + RIM - 2], east[z * RIM]);
        }
    }

    /** Trees that stand alone are not lost in wider columns: about as many of them, and about as much of the ground below them. */
    @Test
    void lonelyTreesAreSeenAtEveryLevel() {
        int[] blocks = new int[3];
        for (int level = 0; level < 3; level++) {
            for (int p = 0; p < Math.max(1, 16 >> 2 * level); p++) {
                long[] c = wood(level, p % 4, p / 4, LONELY, LandTree.OAK, 0);
                for (int z = 1; z <= N; z++) for (int x = 1; x <= N; x++) if (LandColumn.kind(c[z * RIM + x]) == LandColumn.TREE) blocks[level] += 1 << 2 * level;
            }
        }
        assertTrue(blocks[0] > 0 && blocks[1] > 0 && blocks[2] > 0, Arrays.toString(blocks));
    }

    /** What a finished piece shows of one column: the ground, and from where to where the crown goes. */
    private record Seen(int[] floor, int[] low, int[] top) {
    }

    private static Seen tops(LandMesher.Mesh m) {
        int none = Integer.MIN_VALUE;
        int[] floor = new int[N * N], low = new int[N * N], top = new int[N * N];
        Arrays.fill(floor, none);
        Arrays.fill(low, none);
        Arrays.fill(top, none);
        for (int i = 0; i < m.starts()[LandMesher.SKIRTS]; i++) {
            if (i % LandMesher.PAGE == 0 || i >= m.starts()[1] && i < m.starts()[LandMesher.DOWN]) continue;
            int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], y = LandMesher.top(b);
            boolean down = i >= m.starts()[LandMesher.DOWN];
            assertEquals(0, a >>> 20 & 7);
            if (down) assertEquals(1, b >>> 28 & 1);
            boolean leaves = LandSkin.leaves(a >>> 27);
            for (int z = 0; z <= (a >>> 15 & 31); z++) for (int x = 0; x <= (a >>> 10 & 31); x++) {
                int at = ((a >>> 5 & 31) + z) * N + (a & 31) + x;
                int[] to = down ? low : leaves ? top : floor;
                assertEquals(none, to[at], "drawn once");
                to[at] = y;
            }
        }
        for (int i = 0; i < N * N; i++) {
            if (top[i] != none && low[i] == none) assertEquals(none, floor[i], "leaves on the ground hide it");
            if (low[i] != none) assertTrue(floor[i] != none && low[i] > floor[i] && top[i] > low[i]);
        }
        return new Seen(floor, low, top);
    }

    private static boolean solid(Seen s, int at, int y) {
        int none = Integer.MIN_VALUE;
        return y < s.floor[at] || s.top[at] != none && y < s.top[at] && (s.low[at] == none || y >= s.low[at]);
    }

    /** Whatever can be seen from outside has a side: ground, crowns above and below each other, one that hangs beside a hill. And no wall stands in the open air. */
    @Test
    void crownsAndGroundAreClosedOnAllSides() {
        for (int round = 0; round < 24; round++) {
            int level = round & 1;
            long[] c = wood(level, round, -round, WOOD, round % LandTree.KINDS, round % 5);
            if (round % 3 == 0) for (int i = 0; i < c.length; i++) if (LandColumn.kind(c[i]) == LandColumn.TREE) c[i] = LandColumn.of(LandColumn.TREE, LandColumn.top(c[i]), LandColumn.ground(c[i]), LandColumn.rgb(c[i]), 0, false);
            LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, round, -round), c);
            Seen s = tops(m);
            Set<Long> walls = new HashSet<>();
            for (int i = m.starts()[1]; i < m.starts()[LandMesher.DOWN]; i++) {
                if (i % LandMesher.PAGE == 0) continue;
                int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], side = a >>> 20 & 7;
                if (side == LandMesher.TRUNK) continue;
                assertTrue(i >= m.starts()[side] && i < m.starts()[side + 1]);
                for (int k = 0; k <= (a >>> 10 & 31); k++) for (int y = LandMesher.top(b) - LandMesher.drop(a, b); y < LandMesher.top(b); y++) {
                    int at = (a & 31) + (side <= 2 ? k : 0) + N * ((a >>> 5 & 31) + (side <= 2 ? 0 : k));
                    assertTrue(walls.add((long) side << 40 | (long) at << 20 | y), "two walls in one place would flicker");
                }
            }
            int[] step = {0, -N, N, -1, 1};
            for (int side = 1; side < 5; side++) for (int at = 0; at < N * N; at++) {
                boolean edge = side == 1 ? at < N : side == 2 ? at >= N * N - N : side == 3 ? at % N == 0 : at % N == N - 1;
                if (edge) continue; // the piece beside it is another mesh
                for (int y = 0; y < 200; y++) {
                    boolean own = solid(s, at, y), beside = solid(s, at + step[side], y), wall = walls.contains((long) side << 40 | (long) at << 20 | y);
                    if (own && !beside) assertTrue(wall, "round " + round + ": a hole at " + at + ", side " + side + ", height " + y);
                    if (wall && !own && !beside) assertTrue(solid(s, at, y + 1), "a wall in the open air");
                }
            }
        }
    }

    /** Between two pieces nothing is open either, whatever level the other one has: the skirts cover what a crown beside another one hides. */
    @Test
    void crownsAreClosedAtTheEdgeOfAPiece() {
        long[] c = new long[RIM * RIM];
        Arrays.fill(c, LandColumn.tree(80, 70, 6, 0x283F28, 0, LandTree.SPRUCE, false));
        LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(1, 0, 0), c);
        int[] crowns = new int[5];
        for (int i = m.starts()[LandMesher.SKIRTS]; i < m.starts()[LandMesher.BORDERS]; i++) {
            if (i % LandMesher.PAGE == 0) continue;
            int a = m.slots()[2 * i], b = m.slots()[2 * i + 1];
            if (LandMesher.top(b) != 80) continue;
            assertEquals(4, LandMesher.drop(a, b));
            crowns[a >>> 20 & 7] += (a >>> 10 & 31) + 1;
        }
        assertArrayEquals(new int[]{0, N, N, N, N}, crowns);
    }

    /** 0.6.3 has stored trees with more air below them than the number can say. They are on many disks, and no green tower goes down from them. */
    @Test
    void noTowerBelowATreeThatHangsTooHigh() {
        for (int level = 0; level <= 4; level++) {
            long[] c = new long[RIM * RIM];
            Arrays.fill(c, LandColumn.of(LandColumn.GROUND, 70, 70, 0x55AA55, 0, true));
            c[10 * RIM + 10] = LandColumn.tree(240, 70, 160, 0x283F28, 0, LandTree.SPRUCE, true);
            LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, 5, 5), c);
            int walls = 0;
            for (int i = 0; i < m.count(); i++) {
                if (i % LandMesher.PAGE == 0) continue;
                int a = m.slots()[2 * i], b = m.slots()[2 * i + 1], side = a >>> 20 & 7;
                if (side == 0 || LandMesher.top(b) <= 70 + (1 << level)) continue; // the ground itself
                assertTrue(side != LandMesher.TRUNK, "no trunk down to the valley");
                assertTrue(LandMesher.drop(a, b) <= Math.max(8, 1 << level) + 1, "level " + level);
                walls++;
            }
            assertTrue(walls >= 4);
        }
    }

    @Test
    void trunksStandBelowTheirCrownsAndAreThin() {
        for (int level = 0; level <= LandMesher.SHAPES; level++) {
            long[] c = new long[RIM * RIM];
            Arrays.fill(c, LandColumn.of(LandColumn.GROUND, 70, 70, 0x55AA55, 0, true));
            for (int z = 9; z < 12; z++) for (int x = 9; x < 12; x++) c[z * RIM + x] = LandColumn.tree(78, 70, 4, 0x2B4E18, 0, LandTree.BIRCH, z == 10 && x == 10);
            LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, 5, 5), c);
            int ways = 0;
            for (int i = 0; i < m.count(); i++) {
                if (i % LandMesher.PAGE == 0 || (m.slots()[2 * i] >>> 20 & 7) != LandMesher.TRUNK) continue;
                int a = m.slots()[2 * i], b = m.slots()[2 * i + 1];
                assertEquals(9 | 9 << 5, a & 1023);
                assertEquals(74, LandMesher.top(b));
                assertEquals(4, LandMesher.drop(a, b));
                assertEquals(LandKind.WOOD, m.kinds()[i]);
                assertTrue(i >= m.starts()[1 + (b >>> 28 & 3)] && i < m.starts()[2 + (b >>> 28 & 3)], "among the walls that look the same way");
                ways |= 1 << (b >>> 28 & 3);
            }
            assertEquals(15, ways);
            // The ground goes on below the crown.
            assertEquals(70, tops(m).floor[9 * N + 9]);
            LandVertices.Both v = LandVertices.make(m, true, 15, new int[16], true);
            int trunks = 0, under = 0;
            var d = v.solid().data();
            for (int q = 0; q < v.solid().count(); q += 4) {
                if (d.get(q * 16 + 13) == 0) under++;
                if (d.get(q * 16 + 12) != LandKind.WOOD) continue;
                trunks++;
                int x0 = 99999, x1 = 0, z0 = 99999, z1 = 0;
                for (int k = 0; k < 4; k++) {
                    int x = d.getShort((q + k) * 16), z = d.getShort((q + k) * 16 + 4);
                    x0 = Math.min(x0, x);
                    x1 = Math.max(x1, x);
                    z0 = Math.min(z0, z);
                    z1 = Math.max(z1, z);
                }
                assertEquals(1, x1 - x0 + z1 - z0, "one block wide, however wide the column is");
                assertTrue(x0 >= 9 << level && x1 <= 10 << level && z0 >= 9 << level && z1 <= 10 << level);
            }
            assertEquals(4, trunks);
            assertTrue(under > 0, "a pack sees the lower side of a crown too");
            v.free();
        }
    }

    /** From below one sees the lower side of a crown, so its corners go round the other way than those of a top. */
    @Test
    void theLowerSideLooksDown() {
        long[] c = new long[RIM * RIM];
        Arrays.fill(c, LandColumn.of(LandColumn.GROUND, 70, 70, 0x55AA55, 0, true));
        c[10 * RIM + 10] = LandColumn.tree(78, 70, 4, 0x2B4E18, 0, LandTree.OAK, false);
        LandVertices.Both v = LandVertices.make(new LandMesher().mesh(LandKey.of(0, 0, 0), c), true, 15, new int[16], true);
        var d = v.solid().data();
        int up = 0, down = 0;
        for (int q = 0; q < v.solid().count(); q += 4) {
            int way = d.get(q * 16 + 13);
            if (way > 1) continue;
            int[] x = new int[3], z = new int[3];
            for (int k = 0; k < 3; k++) {
                x[k] = d.getShort((q + k) * 16);
                z[k] = d.getShort((q + k) * 16 + 4);
            }
            int turn = (x[1] - x[0]) * (z[2] - z[0]) - (z[1] - z[0]) * (x[2] - x[0]);
            assertTrue(way == 1 ? turn < 0 : turn > 0);
            if (way == 1) up++;
            else down++;
        }
        assertTrue(up > 1);
        assertEquals(1, down);
        v.free();
    }

    /** Land that older versions have stored, or a server has sent: a height and a colour. */
    @Test
    void treesWithoutAShapeGetOne() {
        long ground = LandColumn.markSeen(LandColumn.of(LandColumn.GROUND, 70, 70, 0x55AA55, 0, true));
        long[] c = new long[LandKey.COLUMNS];
        Arrays.fill(c, ground);
        // An oak as the game grows it: two blocks of leaves on a cross, five by five below.
        for (int z = 10; z < 15; z++) for (int x = 10; x < 15; x++) {
            int away = Math.abs(x - 12) + Math.abs(z - 12);
            c[z * N + x] = LandColumn.markSeen(LandColumn.of(LandColumn.TREE, away < 2 ? 77 : 75, 70, 0x2B4E18, 3, false));
        }
        long[] old = c.clone();
        LandTree.grow(0, c);
        int trunks = 0;
        for (int i = 0; i < c.length; i++) {
            if (LandColumn.kind(old[i]) != LandColumn.TREE) {
                assertEquals(old[i], c[i]);
                continue;
            }
            assertTrue(LandColumn.shaped(c[i]) && LandColumn.seen(c[i]));
            assertEquals(3, LandColumn.gap(c[i]), "the crown is four blocks thick at its highest place and level below");
            assertEquals(LandColumn.top(old[i]), LandColumn.top(c[i]));
            if (!LandColumn.trunk(c[i])) continue;
            trunks++;
            assertTrue(Math.abs(i % N - 12) + Math.abs(i / N - 12) < 2, "below the highest leaves");
        }
        assertEquals(1, trunks);
        long[] again = c.clone();
        LandTree.grow(0, again);
        assertArrayEquals(c, again, "once");
        for (int level = 1; level < 6; level++) {
            long[] wide = old.clone();
            LandTree.grow(level, wide);
            for (int i = 0; i < wide.length; i++) assertEquals(LandColumn.kind(old[i]) == LandColumn.TREE, LandColumn.shaped(wide[i]));
        }
    }

    @Test
    void mergedTreesStayTrees() {
        long leaves = LandColumn.tree(80, 70, 6, 0x283F28, 0, LandTree.SPRUCE, false), trunk = LandColumn.tree(82, 70, 5, 0x283F28, 0, LandTree.SPRUCE, true);
        long ground = LandColumn.of(LandColumn.GROUND, 71, 71, 0x55AA55, 0, true), sea = LandColumn.water(63, 40, 0x3F76E4, 0, 1);
        long two = LandColumn.merge(leaves, trunk, leaves, leaves, 1);
        assertTrue(LandColumn.shaped(two) && LandColumn.trunk(two));
        assertEquals(LandTree.SPRUCE, LandColumn.tree(two));
        assertEquals(81, LandColumn.top(two));
        assertEquals(5, LandColumn.gap(two));
        // A single trunk is not lost in columns of two blocks, and a half is enough in columns of four.
        assertEquals(LandColumn.TREE, LandColumn.kind(LandColumn.merge(ground, trunk, ground, ground, 1)));
        assertEquals(LandColumn.TREE, LandColumn.kind(LandColumn.merge(ground, leaves, ground, leaves, 2)));
        // Trees do not lift the clearing beside them, and the ground among them is as high as it is.
        assertEquals(71, LandColumn.top(LandColumn.merge(ground, ground, ground, ground, 3)));
        assertEquals(LandColumn.rgb(ground), LandColumn.rgb(LandColumn.merge(ground, leaves, ground, ground, 1)));
        assertEquals(63, LandColumn.top(LandColumn.merge(sea, sea, sea, LandColumn.tree(75, 63, 5, 0x283F28, 0, 7, false), 1)));
        assertFalse(LandColumn.trunk(LandColumn.merge(trunk, trunk, trunk, trunk, 3)));
    }

    /** Trees at the edge of an island 150 blocks up: over the ground beside it there is none of them, on a cliff of 30 blocks their crowns hang in the air. */
    @Test
    void noTowerBelowTreesAtAnEdge() {
        int over = 0;
        for (int high : new int[]{30, 150}) for (int level = 0; level < 3; level++) for (int z = 0; z < 400; z++) for (int x = -12; x < 0; x++) {
            long c = LandTree.column(level, x << level, z << level, 70, (a, b) -> a >= 0 ? 70 + high : LandGround.NONE, .9, 8, LandTree.OAK, 0x305020);
            if (c == 0) continue;
            assertEquals(30, high);
            assertTrue(LandColumn.gap(c) >= 30, "air down to the ground");
            over++;
        }
        assertTrue(over > 100);
    }

    /** A light wood that was seen was a meadow from afar: most of four columns are no trees. */
    @Test
    void woodsKeepTheirDensity() {
        for (double share : new double[]{.15, .3, .5, .8}) {
            int n = 512;
            double near = 0;
            long[] c = new long[n * n];
            for (int i = 0; i < c.length; i++) {
                int ground = 70 + i % n / 9 % 5;
                long tree = LandTree.column(0, i % n, i / n, ground, (x, z) -> ground, share, 7, LandTree.OAK, 0x305020);
                c[i] = tree != 0 ? tree : LandColumn.of(LandColumn.GROUND, ground, ground, 0x55AA55, 0, true);
            }
            for (int level = 1; level < 7; level++) {
                long[] up = new long[n * n / 4];
                int trees = 0;
                for (int i = 0; i < up.length; i++) {
                    int at = i / (n / 2) * 2 * n + i % (n / 2) * 2;
                    up[i] = LandColumn.merge(c[at], c[at + 1], c[at + n], c[at + n + 1], level);
                    if (LandColumn.kind(up[i]) == LandColumn.TREE) trees++;
                }
                c = up;
                n /= 2;
                // Up to columns of four blocks no single tree is lost, so there are a few more. From there on it stays as it is.
                if (level == 2) near = (double) trees / up.length;
                if (level > 2) assertEquals(near, (double) trees / up.length, .1, "level " + level);
            }
        }
    }

    /** Wide columns have pillars, and say how thick the crown on them is: below it they are dark. */
    @Test
    void pillarsKnowTheirCrown() {
        assertEquals(1, LandMesher.thick(LandColumn.tree(77, 70, 3, 0x2B4E18, 0, LandTree.OAK, false)));
        assertEquals(3, LandMesher.thick(LandColumn.tree(100, 70, 20, 0x2B4E18, 0, LandTree.JUNGLE, false)));
        assertEquals(0, LandMesher.thick(LandColumn.tree(72, 70, 1, 0x2B4E18, 0, LandTree.OAK, false)), "a bush");
        long[] c = wood(2, 0, 0, WOOD, LandTree.OAK, 1);
        LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(2, 0, 0), c);
        assertEquals(m.starts()[LandMesher.DOWN], m.starts()[LandMesher.SKIRTS]);
        int dark = 0;
        for (int i = m.starts()[1]; i < m.starts()[5]; i++) {
            if (i % LandMesher.PAGE == 0) continue;
            assertNotEquals(LandMesher.TRUNK, m.slots()[2 * i] >>> 20 & 7);
            if (LandSkin.leaves(m.slots()[2 * i] >>> 27) && (m.slots()[2 * i + 1] >>> 28 & 3) == 1) dark++;
        }
        assertTrue(dark > 50, dark + " walls");
    }

    private static int green(int rgb) {
        return rgb >> 8 & 255;
    }

    /** White tops on dark sides twitch when a step is thinner than a pixel: the wider the columns, the closer both are. A field without steps stays white. */
    @Test
    void farStepsLoseTheirContrast() {
        int leaves = 0x283F28, snow = 0xF4F8F8;
        int[][] kinds = {{LandSkin.CAPPED + LandTree.SPRUCE, leaves, leaves}, {LandSkin.SNOW_EARTH, snow, LandPaint.mix(snow, 0x866043, .8)}, {LandSkin.SNOW_STONE, snow, LandPaint.mix(snow, 0x7E7E7E, .55)}};
        for (int[] k : kinds) {
            int before = 256;
            for (int level = 0; level < 6; level++) {
                // one block down for one along
                int top = green(LandSkin.calm(k[0], k[1], true, 4, 0, level)), side = green(LandSkin.calm(k[0], k[2], false, 0, 1 << level, level)), apart = top - side;
                assertTrue(apart > -10 && apart <= before, "level " + level + ": " + top + " and " + side);
                if (level == 0) assertTrue(top > 185, "close trees and steps have clean tops: " + top);
                if (level > 1) assertTrue(apart < 60, "level " + level + ": " + apart);
                before = apart;
            }
        }
        for (int level = 0; level < 6; level++) assertEquals(snow, LandSkin.calm(LandSkin.SNOW_EARTH, snow, true, 0, 0, level));
        for (int skin : new int[]{LandSkin.LEAVES, LandSkin.STONE, LandSkin.SAND, LandSkin.PLAIN}) assertEquals(0x405060, LandSkin.calm(skin, 0x405060, true, 5, 0, 3), "nothing to even out");
    }

    /** How steep it is beside a top, and how far it is from a wall to the next step, are what the colours far away are made from. */
    @Test
    void topsKnowHowSteepItIs() {
        for (int step : new int[]{0, 1, 4}) {
            long[] c = new long[RIM * RIM];
            for (int i = 0; i < c.length; i++) c[i] = LandColumn.of(LandColumn.GROUND, 64 + i / RIM * step / 2, 64, 0xF4F8F8, 0, true);
            LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(0, 0, 0), c);
            int least = 9, most = -1;
            for (int i = 0; i < m.starts()[1]; i++) {
                if (i % LandMesher.PAGE == 0) continue;
                least = Math.min(least, m.slots()[2 * i + 1] >>> 29);
                most = Math.max(most, m.slots()[2 * i + 1] >>> 29);
            }
            if (step == 0) assertEquals(0, most);
            else assertTrue((least > 0 || step == 1) && most > 1 && most < 8, "step " + step + ": " + least + " to " + most);
        }
    }

    @Test
    void groundShowsThePicturesItIsMadeOf() {
        assertEquals("grass_block_top", LandSkin.picture(LandSkin.of(LandColumn.of(LandColumn.GROUND, 70, 70, 0x5A8040, 0, true))));
        assertEquals("sand", LandSkin.picture(LandSkin.of(LandColumn.of(LandColumn.GROUND, 70, 70, 0xDBCFA3, 0, false))));
        assertEquals("stone", LandSkin.picture(LandSkin.of(LandColumn.of(LandColumn.GROUND, 70, 70, 0x7E7E7E, 0, false))));
        assertEquals("dirt", LandSkin.picture(LandSkin.of(LandColumn.of(LandColumn.GROUND, 70, 70, 0x896245, 0, false))));
        assertEquals("packed_ice", LandSkin.picture(LandSkin.of(LandColumn.of(LandColumn.GROUND, 63, 50, 0x91B7FD, 0, false))));
        assertEquals("spruce_leaves", LandSkin.picture(LandSkin.of(LandColumn.markCapped(LandColumn.tree(80, 70, 5, 0x283F28, 0, LandTree.SPRUCE, false)))));
        assertEquals("birch_log", LandSkin.picture(LandSkin.BARK + LandTree.BIRCH));
        // Sides under grass: the grass is written down, and what is seen of the earth is what it was.
        int grass = 0x5A8040;
        assertEquals(LandPaint.mix(grass, 0x866043, .3), LandSkin.wall(LandSkin.GRASS, grass));
        assertEquals(LandPaint.mix(grass, 0x866043, .8), LandSkin.wall(LandSkin.CUT, grass));
        assertEquals(0x123456, LandSkin.wall(LandSkin.STONE, 0x123456));
        assertTrue(LandWish.pictures("ultra", true, 1.8) && LandWish.pictures("high", false, 3) && LandWish.pictures("auto", false, 2.5));
        assertFalse(LandWish.pictures("low", false, 8) || LandWish.pictures("medium", false, 5) || LandWish.pictures("auto", true, 3) || LandWish.pictures("auto", false, 4));
    }

    @Test
    void nothingGrowsOnCliffsAndInWater() {
        for (int level = 0; level < 5; level++) {
            int trees = 0, none = 0;
            for (int i = 0; i < 4096; i++) {
                int x = i % 64 << level, z = i / 64 << level;
                if (LandTree.column(level, x, z, 70, (a, b) -> LandGround.NONE, .8, 6, LandTree.OAK, 0x2B4E18) != 0) none++;
                if (LandTree.column(level, x, z, 70, (a, b) -> 70, .8, 6, LandTree.OAK, 0x2B4E18) != 0) trees++;
            }
            assertEquals(0, none, "level " + level);
            assertTrue(trees > 2000, "level " + level + ": " + trees);
        }
    }

    /** A server sends heights and colours. Its trees are given a shape when they arrive, once, and every piece that shows them sees the same. */
    @Test
    void treesOfAServerGetAShapeToo() {
        LandStore store = new LandStore(new LandFiles(null), 16);
        long key = LandKey.of(0, 3, -2);
        long[] sent = new long[LandKey.COLUMNS];
        Arrays.fill(sent, LandColumn.markSeen(LandColumn.of(LandColumn.GROUND, 70, 70, 0x55AA55, 0, true)));
        for (int z = 12; z < 17; z++) for (int x = 27; x < 32; x++) sent[z * N + x] = LandColumn.markSeen(LandColumn.of(LandColumn.TREE, 76, 70, 0x2B4E18, 0, false));
        store.take(key, sent, (x, z) -> false, c -> {
        }, k -> {
        });
        long[] c = store.columns(key, LandStore.NONE), beside = store.withRim(LandKey.of(0, 4, -2), LandStore.NONE);
        int trunks = 0;
        for (long v : c) {
            assertEquals(LandColumn.kind(v) == LandColumn.TREE, LandColumn.shaped(v));
            if (LandColumn.trunk(v)) trunks++;
        }
        assertTrue(trunks == 1 || trunks == 2, "a flat crown five blocks wide: " + trunks);
        for (int z = 0; z < N; z++) assertEquals(c[z * N + N - 1], beside[(z + 1) * RIM]);
    }

    /** A shader pack has no pictures of leaves, so the corners say where it is dark. The ground beside a wood is not touched, and a wood is as bright as before in the mean. */
    @Test
    void leavesHaveDepthForShaderPacks() {
        for (int level = 0; level < 4; level++) {
            LandVertices.Both v = LandVertices.make(new LandMesher().mesh(LandKey.of(level, 0, 0), wood(level, 0, 0, WOOD, LandTree.OAK, 1)), true, 15, new int[16], true);
            var d = v.solid().data();
            double sum = 0;
            int corners = 0, sides = 0;
            Set<Integer> tops = new HashSet<>(), ground = new HashSet<>();
            for (int q = 0; q < v.solid().count(); q += 4) {
                int kind = d.get(q * 16 + 12), way = d.get(q * 16 + 13);
                if (kind == LandKind.GRASS && way == 1) ground.add(d.get(q * 16 + 9) & 255);
                if (kind != LandKind.LEAVES || way == 0) continue;
                for (int k = 0; k < 4; k++) sum += d.get((q + k) * 16 + 9) & 255;
                corners += 4;
                if (way == 1) tops.add(d.get(q * 16 + 9) & 255);
                else {
                    assertTrue((d.get((q + 1) * 16 + 9) & 255) < (d.get(q * 16 + 9) & 255), "darker below");
                    sides++;
                }
            }
            assertTrue(sides > 100 && tops.size() > 5, "level " + level + ": " + tops);
            assertTrue(ground.size() < 9, "the ground, in the shade of a crown and beside steps, but not different from place to place: " + ground);
            assertEquals(0x4E, sum / corners, 0x4E * (level < 2 ? .06 : .12), "level " + level);
            v.free();
        }
    }
}
