package rip.antimatter.land;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Islands in the sky, bridges and ships: they hang in the air, and the ground goes on below them. */
class LandFloatTest {
    private static final int N = LandKey.SIZE, RIM = LandMesher.RIM, LOW = 0, GRASS = 70;

    @BeforeAll
    static void start() {
        SharedConstants.tryDetectVersion();
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    /** One chunk of grass on stone, and what a test puts there. */
    private static class World implements LandReader.Source {
        final Map<Long, BlockState> blocks = new HashMap<>();
        BlockState unknown;
        int asked;

        World box(int x0, int x1, int y0, int y1, int z0, int z1, Block b) {
            for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) for (int y = y0; y <= y1; y++) blocks.put((long) x << 40 | (long) z << 20 | y, b.defaultBlockState());
            return this;
        }

        @Override
        public BlockState at(int x, int y, int z) {
            asked++;
            BlockState s = blocks.get((long) x << 40 | (long) z << 20 | y);
            return s != null ? s : (y >= GRASS ? Blocks.AIR : y == GRASS - 1 ? Blocks.GRASS_BLOCK : Blocks.STONE).defaultBlockState();
        }

        @Override
        public LandWorld.Paint paint(BlockState s) {
            if (s == unknown) return null;
            boolean leaves = s.is(Blocks.OAK_LEAVES);
            return new LandWorld.Paint(leaves ? LandWorld.Paint.LEAVES : s.is(Blocks.OAK_LOG) ? LandWorld.Paint.TRUNK : LandWorld.Paint.SOLID, leaves ? 0x283F28 : 0x808080, null, s.is(Blocks.GRASS_BLOCK), LandTree.OAK);
        }

        @Override
        public int light(int x, int y, int z) {
            return 0;
        }

        long[] read() {
            return read(true);
        }

        long[] read(boolean whole) {
            LandReader r = new LandReader();
            for (int i = 0; i < 256; i++) {
                int y = 300;
                while (y > LOW && at(i & 15, y, i >> 4).isAir()) y--;
                r.tops[i] = y;
            }
            asked = 0;
            assertEquals(whole, r.read(this, 0, 0, LOW));
            return r.columns.clone();
        }
    }

    private static void floats(long v, int top, int thick, int ground) {
        assertTrue(LandColumn.floating(v), "in the air");
        assertEquals(List.of(top, thick, ground), List.of(LandColumn.top(v), LandColumn.thick(v), LandColumn.ground(v)));
    }

    /** All floors of a column, from above: "top-under" for what hangs, the height of the surface for what stands. */
    private static String floors(long[] c, int i) {
        StringBuilder b = new StringBuilder();
        for (int at = i; at < c.length && c[at] != 0; at += 256) b.append(at > i ? " " : "").append(LandColumn.top(c[at])).append(LandColumn.floating(c[at]) ? "-" + LandColumn.under(c[at]) : "");
        return b.toString();
    }

    private static void stands(long v, int top) {
        assertEquals(LandColumn.GROUND, LandColumn.kind(v));
        assertFalse(LandColumn.floating(v));
        assertEquals(top, LandColumn.top(v));
    }

    /** The three slabs of the report: 4, 5 and 12 blocks thick. The first was not there at all, the others went down to the ground. */
    @Test
    void slabsHangInTheAir() {
        for (int thick : new int[]{1, 4, 5, 12, 60, 127}) {
            long[] c = new World().box(0, 9, 150, 149 + thick, 0, 15, Blocks.QUARTZ_BLOCK).read();
            for (int i = 0; i < 256; i++) if ((i & 15) < 10) floats(c[i], 150 + thick, thick, GRASS);
            else stands(c[i], GRASS);
        }
    }

    /** In the middle of a large island nothing in the chunk tells how high it is. */
    @Test
    void theMiddleOfALargeIslandHangsToo() {
        long[] c = new World().box(0, 15, 100, 130, 0, 15, Blocks.STONE).read();
        for (int i = 0; i < 256; i++) assertEquals("131-100 70", floors(c, i));
        // And one with a hill on it.
        c = new World().box(0, 15, 100, 130, 0, 15, Blocks.STONE).box(4, 11, 131, 150, 4, 11, Blocks.STONE).read();
        floats(c[8 << 4 | 8], 151, 51, GRASS);
        floats(c[0], 131, 31, GRASS);
    }

    @Test
    void cavesAndHousesStandOnTheGround() {
        long[] c = new World().box(3, 12, 20, 60, 3, 12, Blocks.AIR).read();
        for (long v : c) stands(v, GRASS);
        c = new World().box(0, 15, 25, 60, 0, 15, Blocks.AIR).read(); // as wide as the chunk
        for (long v : c) stands(v, GRASS);
        // A hill with a cave that is not seen from anywhere above, and a room lower than nine blocks.
        c = new World().box(4, 11, GRASS, 100, 4, 11, Blocks.STONE).box(6, 9, GRASS, GRASS + 7, 6, 9, Blocks.AIR).read();
        for (int z = 4; z < 12; z++) for (int x = 4; x < 12; x++) stands(c[z << 4 | x], 101);
        // The thin crust above a cave on a steep slope: every column looks over the next one, but no air is seen below any of them.
        World w = new World();
        for (int x = 0; x < 16; x++) w.box(x, x, GRASS, GRASS + 5 + 3 * x, 0, 15, Blocks.STONE).box(x, x, 30, GRASS + 3 + 3 * x, 2, 13, Blocks.AIR);
        c = w.read();
        for (int i = 0; i < 256; i++) assertFalse(LandColumn.floating(c[i]));
    }

    /** What leans on a cliff hangs as well: an overhang, a shelf, an arch, the mouth of a cave. They were pillars once, and amplified worlds were full of walls. */
    @Test
    void overhangsHaveTheGroundBelowThem() {
        long[] c = new World().box(0, 5, GRASS, 110, 0, 15, Blocks.STONE).box(6, 10, 100, 110, 0, 15, Blocks.STONE).read();
        for (int i = 0; i < 256; i++) assertEquals((i & 15) < 6 ? "111" : (i & 15) < 11 ? "111-100 70" : "70", floors(c, i));
        // Two shelves above each other.
        c = new World().box(0, 5, GRASS, 110, 0, 15, Blocks.STONE).box(6, 10, 100, 110, 0, 15, Blocks.STONE).box(6, 12, 80, 84, 0, 15, Blocks.STONE).read();
        for (int i = 0; i < 256; i++) assertEquals((i & 15) < 6 ? "111" : (i & 15) < 11 ? "111-100 85-80 70" : (i & 15) < 13 ? "85-80 70" : "70", floors(c, i));
        // A hill with a cave that opens to one side, and a tree above it.
        c = new World().box(3, 12, GRASS, 95, 3, 12, Blocks.STONE).box(5, 12, GRASS, GRASS + 14, 6, 9, Blocks.AIR).box(6, 8, 98, 101, 6, 8, Blocks.OAK_LEAVES).box(7, 7, 96, 99, 7, 7, Blocks.OAK_LOG).read();
        assertEquals("96-85 70", floors(c, 9 << 4 | 10));
        assertEquals("102 96-85 70", floors(c, 7 << 4 | 7));
        assertEquals("96", floors(c, 4 << 4 | 7));
        assertTrue(LandColumn.trunk(c[7 << 4 | 7]), "the tree above the cave is one");
        assertEquals(96, LandColumn.ground(c[7 << 4 | 7]));
        // An arch thicker than one floor can say.
        c = new World().box(0, 7, 100, 299, 0, 15, Blocks.STONE).read();
        assertEquals("300-173 173-100 70", floors(c, 0));
        // The sky shines into a room that is open to the next chunk only.
        World w = new World() {
            @Override
            public int sky(int x, int y, int z) {
                return y > 30 && y < 50 ? Math.max(0, x - 4) : 0;
            }
        };
        w.box(0, 15, 30, 50, 0, 15, Blocks.AIR);
        assertEquals("70", floors(w.read(), 0), "nothing around is lower than it, so nobody can look in");
        c = new World() {
            @Override
            public int sky(int x, int y, int z) {
                return y > 30 && y < 50 ? Math.max(0, x - 4) : 0;
            }

            @Override
            public int lowest() {
                return 31;
            }
        }.box(0, 15, 30, 50, 0, 15, Blocks.AIR).read();
        assertEquals("70-51 30", floors(c, 0));
    }

    /** One that is tied to the ground with a tower or a chain still floats, and so does a bridge between two cliffs. */
    @Test
    void aTowerBelowAnIslandDoesNotMakeItAPillar() {
        long[] c = new World().box(1, 14, 120, 130, 1, 14, Blocks.STONE).box(7, 8, GRASS, 119, 7, 8, Blocks.STONE).read();
        floats(c[2 << 4 | 2], 131, 11, GRASS);
        stands(c[7 << 4 | 7], 131);
        c = new World().box(0, 2, GRASS, 110, 0, 15, Blocks.STONE).box(13, 15, GRASS, 110, 0, 15, Blocks.STONE).box(3, 12, 108, 110, 6, 8, Blocks.STONE).read();
        floats(c[7 << 4 | 7], 111, 3, GRASS);
        stands(c[7 << 4 | 1], 111);
    }

    /** A bridge is there. What is thin and stands alone in the air is not, and never a tower. */
    @Test
    void bridgesStayAndLonelyBlocksDoNot() {
        World w = new World().box(0, 15, 90, 90, 7, 7, Blocks.STONE).box(3, 3, 90, 91, 2, 2, Blocks.STONE).box(12, 12, 90, 90, 6, 6, Blocks.STONE);
        long[] c = w.read();
        for (int x = 0; x < 16; x++) floats(c[7 << 4 | x], 91, 1, GRASS);
        stands(c[2 << 4 | 3], GRASS);
        stands(c[6 << 4 | 12], GRASS);
    }

    @Test
    void anIslandAboveAnIslandHasTheGroundBelowIt() {
        long[] c = new World().box(0, 7, 100, 110, 0, 7, Blocks.STONE).box(0, 7, 200, 210, 0, 7, Blocks.STONE).read();
        assertEquals("211-200 111-100 70", floors(c, 0));
        c = new World().box(2, 13, 100, 110, 2, 13, Blocks.STONE).box(5, 8, 200, 210, 5, 8, Blocks.STONE).read();
        assertEquals("211-200 111-100 70", floors(c, 6 << 4 | 6));
        floats(c[3 << 4 | 3], 111, 11, GRASS);
        // A hill with a cave below it: the hill is the ground, not the floor of the cave.
        c = new World().box(0, 15, GRASS, 95, 0, 15, Blocks.STONE).box(2, 12, 40, 80, 2, 12, Blocks.AIR).box(3, 11, 150, 160, 3, 11, Blocks.STONE).read();
        for (int z = 3; z < 12; z++) for (int x = 3; x < 12; x++) floats(c[z << 4 | x], 161, 11, 96);
        for (int i = 0; i < 16; i++) stands(c[i], 96);
    }

    /** A castle in the sky with a hall that is higher than nine blocks is one thing. */
    @Test
    void aHallInAFloatingCastleIsPartOfIt() {
        long[] c = new World().box(2, 13, 120, 145, 2, 13, Blocks.STONE).box(3, 12, 124, 141, 3, 12, Blocks.AIR).read();
        for (int z = 2; z < 14; z++) for (int x = 2; x < 14; x++) floats(c[z << 4 | x], 146, 26, GRASS);
    }

    /** A tree on an island is a tree, with the island below it and the ground below that. */
    @Test
    void whatGrowsOnAnIslandHangsWithIt() {
        long[] c = new World().box(0, 7, 100, 110, 0, 15, Blocks.STONE).box(3, 5, 113, 116, 3, 5, Blocks.OAK_LEAVES).box(4, 4, 111, 114, 4, 4, Blocks.OAK_LOG)
                .box(12, 14, 73, 76, 12, 14, Blocks.OAK_LEAVES).box(13, 13, 70, 74, 13, 13, Blocks.OAK_LOG).read();
        for (int z = 3; z <= 5; z++) for (int x = 3; x <= 5; x++) assertEquals("117 111-100 70", floors(c, z << 4 | x));
        assertTrue(LandColumn.trunk(c[4 << 4 | 4]));
        assertEquals(0x283F28 & 0xF8FEF8, LandColumn.rgb(c[4 << 4 | 4]) & 0xF8FEF8);
        // A tree on the ground beside it is one as before.
        assertTrue(LandColumn.trunk(c[13 << 4 | 13]));
        assertEquals(3, LandColumn.gap(c[13 << 4 | 13]));
    }

    /** A block below it whose colour nobody knows yet: the chunk is read again. */
    @Test
    void itWaitsForTheColourOfTheGround() {
        World w = new World().box(0, 7, 100, 110, 0, 15, Blocks.STONE);
        w.unknown = Blocks.GRASS_BLOCK.defaultBlockState();
        w.read(false);
        w.unknown = null;
        floats(w.read()[0], 111, 11, GRASS);
    }

    /** Flat land is nearly all there is, and it costs a few blocks more to look at. */
    @Test
    void flatLandCostsNothing() {
        World w = new World();
        w.read();
        assertTrue(w.asked < 256 * 6 + LandColumn.MOST_THICK * 4, "asked for " + w.asked + " blocks");
    }

    /** What an older version, or the mod of a player who goes back to one, reads in the same number: the pillar it always had. */
    @Test
    void olderVersionsSeeWhatTheyAlwaysSaw() {
        long plain = LandColumn.markSeen(LandColumn.of(LandColumn.GROUND, 162, 162, 0xECE6DF, 3, false)), v = LandColumn.floating(plain, 70, 100);
        assertEquals(LandColumn.top(plain), LandColumn.top(v));
        assertEquals(LandColumn.kind(plain), LandColumn.kind(v));
        assertEquals(3, LandColumn.light(v));
        assertTrue(LandColumn.seen(v) && !LandColumn.grassy(v) && !LandColumn.shaped(v));
        for (int shift = 0; shift < 24; shift += 8) assertEquals(0xECE6DF >> shift & 255, (int) (v >> shift) & 255, 7);
        for (int thick = 1; thick <= 127; thick++) assertEquals(thick, LandColumn.thick(LandColumn.floating(plain, 20, thick)));
        long drift = LandColumn.markIcy(LandColumn.markGrassy(LandColumn.markDrift(plain)));
        v = LandColumn.floating(drift, 70, 127);
        assertTrue(LandColumn.drift(v) && LandColumn.icy(v) && LandColumn.grassy(v));
    }

    @Test
    void farAwayItStaysInTheAirAndBridgesDoNotGrow() {
        long g = LandColumn.of(LandColumn.GROUND, 70, 70, 0x55AA55, 0, true), f = LandColumn.floating(LandColumn.of(LandColumn.GROUND, 160, 160, 0xE8E0D8, 0, false), 72, 10), t = LandColumn.tree(78, 70, 4, 0x2B4E18, 0, LandTree.BIRCH, true);
        floats(LandColumn.merge(f, f, f, g, 5), 160, 10, 70);
        floats(LandColumn.merge(f, f, f, t, 1), 160, 10, 70);
        for (int level = 1; level < 7; level++) {
            long two = LandColumn.merge(f, f, g, g, level), one = LandColumn.merge(f, g, g, g, level);
            if (level < 3) floats(two, 160, 10, 70);
            else stands(two, 70);
            stands(one, 70);
            assertEquals(LandColumn.rgb(g), LandColumn.rgb(one), "the ground below it has its own colour");
            assertTrue(LandColumn.grassy(one));
        }
        // Not something in the middle between an island and a ledge far below it.
        long ledge = LandColumn.floating(LandColumn.of(LandColumn.GROUND, 110, 110, 0x808080, 0, false), 20, 12);
        for (int level = 1; level < 7; level++) {
            floats(LandColumn.merge(f, f, f, ledge, level), 160, 10, 72);
            floats(LandColumn.merge(f, f, ledge, ledge, level), 160, 10, 72);
            stands(LandColumn.merge(ledge, g, g, g, level), 70);
        }
        // With water, trees and nothing beside it there is always an answer.
        long w = LandColumn.water(63, 50, 0x3F76E4, 0, 1), none = LandColumn.nothing();
        long[] all = {0, g, f, t, w, none};
        for (int level = 1; level < 8; level++) for (long a : all) for (long b : all) for (long c : all) for (long d : all) {
            long m = LandColumn.merge(a, b, c, d, level);
            assertEquals(a == 0 && b == 0 && c == 0 && d == 0, m == 0);
            if (LandColumn.floating(m)) assertTrue(LandColumn.ground(m) < LandColumn.top(m) - LandColumn.thick(m));
        }
    }

    /** Islands of all shapes over hills, at all levels: whatever can be seen from outside has a side, above and below, and no wall stands in the open air. */
    @Test
    void islandsAreClosedOnAllSides() {
        int hanging = 0;
        for (int round = 0; round < 40; round++) {
            int level = round % 5, step = level < 2 ? 1 : 1 << level - 1;
            Random random = new Random(round);
            long[] c = new long[RIM * RIM];
            int cx = 6 + random.nextInt(20), cz = 6 + random.nextInt(20), r = 3 + random.nextInt(14);
            for (int z = 0; z < RIM; z++) for (int x = 0; x < RIM; x++) {
                int ground = (70 + (x * (round % 4) >> 2) + (z * (round % 3) >> 1) + step / 2) / step * step;
                long v = LandColumn.of(LandColumn.GROUND, ground, ground, 0x55AA55, 0, true);
                double away = Math.hypot(x - cx, z - cz);
                if (away < r) {
                    int thick = 1 + (int) ((r - away) * (1 + round % 3)) * step, top = 220 / step * step + (int) (r - away) / 3 * step;
                    thick = Math.min(thick, top - ground - 2 * step); // one that reaches the ground stands on it
                    v = LandColumn.floating(LandColumn.markSeen(LandColumn.of(LandColumn.GROUND, top, top, round % 2 == 0 ? 0x55AA55 : 0xE8E0D8, 0, round % 2 == 0)), ground, thick);
                }
                c[z * RIM + x] = v;
            }
            LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(level, round, -round), c);
            int none = Integer.MIN_VALUE;
            int[] floor = new int[N * N], low = new int[N * N], top = new int[N * N];
            for (int[] a : new int[][]{floor, low, top}) Arrays.fill(a, none);
            Set<Long> walls = new HashSet<>();
            for (int i = 0; i < m.starts()[LandMesher.SKIRTS]; i++) {
                if (i % LandMesher.PAGE == 0) continue;
                int a = m.slots()[i * 2], b = m.slots()[i * 2 + 1], side = a >>> 20 & 7, y = LandMesher.top(b), at = (a & 31) + N * (a >>> 5 & 31);
                if (side == 0) {
                    boolean down = i >= m.starts()[LandMesher.DOWN];
                    for (int z = 0; z <= (a >>> 15 & 31); z++) for (int x = 0; x <= (a >>> 10 & 31); x++) {
                        int[] to = down ? low : LandColumn.floating(c[((a >>> 5 & 31) + z + 1) * RIM + (a & 31) + x + 1]) && y > 180 ? top : floor;
                        assertEquals(none, to[at + z * N + x], "drawn once");
                        to[at + z * N + x] = y;
                    }
                } else for (int k = 0; k <= (a >>> 10 & 31); k++) for (int h = y - LandMesher.drop(a, b); h < y; h++)
                    assertTrue(walls.add((long) side << 40 | (long) (at + (side <= 2 ? k : k * N)) << 20 | h), "two walls in one place would flicker");
            }
            for (int i = 0; i < N * N; i++) {
                long v = c[(i / N + 1) * RIM + i % N + 1];
                assertTrue(floor[i] != none, "ground everywhere");
                assertEquals(LandColumn.floating(v), top[i] != none);
                assertEquals(top[i] != none, low[i] != none, "above and below");
                if (top[i] == none) continue;
                hanging++;
                assertEquals(LandColumn.top(v), top[i], step);
                assertTrue(low[i] > floor[i] && low[i] < top[i]);
                assertEquals(LandColumn.top(v) - LandColumn.thick(v), low[i], step);
            }
            int[] steps = {0, -N, N, -1, 1};
            for (int side = 1; side < 5; side++) for (int at = 0; at < N * N; at++) {
                if (side == 1 ? at < N : side == 2 ? at >= N * N - N : side == 3 ? at % N == 0 : at % N == N - 1) continue;
                int n = at + steps[side];
                for (int y = 0; y < 400; y++) {
                    boolean own = y < floor[at] || top[at] != none && y >= low[at] && y < top[at], beside = y < floor[n] || top[n] != none && y >= low[n] && y < top[n];
                    boolean wall = walls.contains((long) side << 40 | (long) at << 20 | y);
                    if (own && !beside) assertTrue(wall, "round " + round + ": a hole at " + at + ", side " + side + ", height " + y);
                    if (wall && !own && !beside) assertTrue(top[at] != none && y == low[at] - 1, "a wall in the open air");
                }
            }
        }
        assertTrue(hanging > 5000);
    }

    /** A cliff stays one at every level. Its mean height would be a step in the middle of it, where nothing is. */
    @Test
    void cliffsStayCliffs() {
        long high = LandColumn.of(LandColumn.GROUND, 160, 160, 0x808080, 0, false), low = LandColumn.of(LandColumn.GROUND, 70, 70, 0x55AA55, 0, true);
        for (int level = 1; level < 5; level++) {
            stands(LandColumn.merge(high, high, low, low, level), 160);
            stands(LandColumn.merge(high, low, low, low, level), 70);
            stands(LandColumn.merge(high, high, high, low, level), 160);
            assertEquals(LandColumn.rgb(low), LandColumn.rgb(LandColumn.merge(high, low, low, low, level)), "and every part has its own colour");
        }
        // A slope is one.
        long[] s = new long[4];
        for (int i = 0; i < 4; i++) s[i] = LandColumn.of(LandColumn.GROUND, 70 + 2 * i, 70 + 2 * i, 0x808080, 0, false);
        stands(LandColumn.merge(s[0], s[1], s[2], s[3], 2), 73);
    }

    /** An overhang at every level: the slab beside its cliff is joined to it, and the ground below stays where it is, at its own height and in its own colour. */
    @Test
    void overhangsAreMergedWithTheGroundBelowThem() {
        long cliff = LandColumn.of(LandColumn.GROUND, 160, 160, 0x808080, 0, false), slab = LandColumn.floating(cliff, 70, 20), low = LandColumn.dim(LandColumn.of(LandColumn.GROUND, 70, 70, 0x55A854, 0, true), 2);
        long tree = LandColumn.tree(168, 160, 3, 0x283F28, 0, LandTree.OAK, false);
        LandStack s = new LandStack();
        for (int level = 1; level < 4; level++) {
            // Two of the cliff, two of its overhang: solid at the height of the slab everywhere, and below it half of it.
            long[] c = {cliff, slab, cliff, slab, 0, low, 0, low};
            assertEquals(1, s.merge(c, 4, 0, 1, 2, 3, level), "of two and two the cliff");
            stands(s.out[0], 160);
            c = new long[]{slab, slab, slab, cliff, low, low, low, 0};
            assertEquals(2, s.merge(c, 4, 0, 1, 2, 3, level));
            floats(s.out[0], 160, 20, 70);
            stands(s.out[1], 70);
            assertEquals(2, LandColumn.dim(s.out[1]));
            assertEquals(LandColumn.rgb(low) & 0xFCFCFC, LandColumn.rgb(s.out[1]) & 0xFCFCFC);
            // With a tree on it. Close by that is one of its own, farther away it makes the slab green.
            c = new long[]{tree, tree, tree, slab, slab, slab, slab, low, low, low, low, 0};
            assertEquals(level <= LandMesher.SHAPES ? 3 : 2, s.merge(c, 4, 0, 1, 2, 3, level));
            assertEquals(140, LandColumn.under(s.out[level <= LandMesher.SHAPES ? 1 : 0]));
            // Two above each other stay two.
            long upper = LandColumn.floating(LandColumn.at(cliff, 260), 160, 10);
            c = new long[]{upper, upper, upper, upper, slab, slab, slab, slab, low, low, low, low};
            assertEquals(3, s.merge(c, 4, 0, 1, 2, 3, level));
            floats(s.out[0], 260, 10, 160);
            floats(s.out[1], 160, 20, 70);
            stands(s.out[2], 70);
        }
    }

    /** What is below hanging land is kept on disk, behind what older versions read. */
    @Test
    void allFloorsAreKept(@org.junit.jupiter.api.io.TempDir java.nio.file.Path folder) {
        long[] c = new long[3 * LandKey.COLUMNS];
        for (int i = 0; i < LandKey.COLUMNS; i++) {
            c[i] = LandColumn.markSeen(LandColumn.floating(LandColumn.of(LandColumn.GROUND, 200 + i % 7, 0, 0x808080, 0, false), 130, 12));
            c[LandKey.COLUMNS + i] = i % 3 == 0 ? 0 : LandColumn.markSeen(LandColumn.floating(LandColumn.of(LandColumn.GROUND, 130, 0, 0x808080, 0, false), 70, 12));
            c[2 * LandKey.COLUMNS + i] = i % 3 == 0 ? 0 : LandColumn.markSeen(LandColumn.of(LandColumn.GROUND, 70, 70, 0x55AA55, 0, true));
        }
        long a = LandKey.of(0, 3, -4), b = LandKey.of(0, 4, -4);
        long[] plain = new long[LandKey.COLUMNS];
        Arrays.fill(plain, LandColumn.of(LandColumn.GROUND, 70, 70, 0x55AA55, 0, true));
        LandFiles files = new LandFiles(folder, true);
        files.write(a, c);
        files.write(b, plain);
        files.save();
        LandFiles again = new LandFiles(folder, true);
        org.junit.jupiter.api.Assertions.assertArrayEquals(c, again.read(a));
        org.junit.jupiter.api.Assertions.assertArrayEquals(plain, again.read(b));
        // Rewritten without anything in the air, nothing is left of it.
        again.write(a, plain);
        again.save();
        org.junit.jupiter.api.Assertions.assertArrayEquals(plain, new LandFiles(folder, true).read(a));
    }

    /** What is seen from below is not grass, and a shader pack gets the same faces. */
    @Test
    void theLowerSideIsEarthOrStone() {
        for (int thick : new int[]{3, 20}) {
            long[] c = new long[RIM * RIM];
            Arrays.fill(c, LandColumn.of(LandColumn.GROUND, 70, 70, 0x55AA55, 0, true));
            for (int z = 9; z < 20; z++) for (int x = 9; x < 20; x++) c[z * RIM + x] = LandColumn.floating(LandColumn.markSeen(LandColumn.of(LandColumn.GROUND, 160, 160, 0x55AA55, 0, true)), 70, thick);
            LandMesher.Mesh m = new LandMesher().mesh(LandKey.of(0, 5, 5), c);
            int seen = 0;
            for (int i = m.starts()[LandMesher.DOWN]; i < m.starts()[LandMesher.SKIRTS]; i++) {
                if (i % LandMesher.PAGE == 0) continue;
                assertEquals(thick > LandMesher.EARTHEN ? LandSkin.STONE : LandSkin.EARTH, m.slots()[i * 2] >>> 27);
                seen++;
            }
            assertTrue(seen > 0);
            LandVertices.Both v = LandVertices.make(m, true, 15, new int[16], true);
            int under = 0;
            for (int q = 0; q < v.solid().count(); q += 4) if (v.solid().data().get(q * 16 + 13) == 0) under++;
            assertEquals(seen, under);
            v.free();
        }
    }
}
