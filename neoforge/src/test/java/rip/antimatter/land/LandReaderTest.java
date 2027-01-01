package rip.antimatter.land;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is read out of real trees: where the crown begins, and whether the trunk stands there. */
class LandReaderTest {
    private static final int LOW = 0, HIGH = 120, GRASS = 70;

    @BeforeAll
    static void start() {
        SharedConstants.tryDetectVersion();
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    /** A small world: stone and a block of grass on it, and whatever a test puts there. */
    private static final class World implements LandReader.Source {
        final Map<Long, BlockState> blocks = new HashMap<>();
        int ground = GRASS;

        World set(int x, int y, int z, Block b) {
            blocks.put((long) x << 40 | (long) z << 20 | y, b.defaultBlockState());
            return this;
        }

        World line(int x, int z, int from, int to, Block b) {
            for (int y = from; y < to; y++) set(x, y, z, b);
            return this;
        }

        @Override
        public BlockState at(int x, int y, int z) {
            BlockState s = blocks.get((long) x << 40 | (long) z << 20 | y);
            return s != null ? s : (y >= ground ? Blocks.AIR : y == ground - 1 ? Blocks.GRASS_BLOCK : Blocks.STONE).defaultBlockState();
        }

        @Override
        public LandWorld.Paint paint(BlockState s) {
            boolean leaves = s.is(Blocks.OAK_LEAVES) || s.is(Blocks.SPRUCE_LEAVES), log = s.is(Blocks.OAK_LOG) || s.is(Blocks.SPRUCE_LOG);
            return new LandWorld.Paint(leaves ? LandWorld.Paint.LEAVES : log ? LandWorld.Paint.TRUNK : s.is(Blocks.WATER) ? LandWorld.Paint.WATER : s.is(Blocks.VINE) ? LandWorld.Paint.SMALL : LandWorld.Paint.SOLID,
                    leaves ? 0x283F28 : 0x808080, null, s.is(Blocks.GRASS_BLOCK), s.is(Blocks.SPRUCE_LEAVES) ? LandTree.SPRUCE : LandTree.OAK);
        }

        @Override
        public int light(int x, int y, int z) {
            return 0;
        }

        long read(int x, int z) {
            int y = HIGH;
            while (y > LOW && at(x, y, z).isAir()) y--;
            return new LandReader().column(this, null, x, z, y, LOW);
        }

        long[] chunk() {
            long[] c = new long[256];
            for (int i = 0; i < 256; i++) c[i] = read(i & 15, i >> 4);
            LandReader.trunks(c, 0);
            return c;
        }
    }

    @Test
    void anOakHasAirBelowItsLeavesAndATrunkInTheMiddle() {
        World w = new World().line(8, 8, 70, 75, Blocks.OAK_LOG).set(8, 75, 8, Blocks.OAK_LEAVES);
        for (int z = 6; z <= 10; z++) for (int x = 6; x <= 10; x++) if (x != 8 || z != 8) w.line(x, z, 72, Math.abs(x - 8) + Math.abs(z - 8) == 1 ? 76 : 74, Blocks.OAK_LEAVES);
        long[] c = w.chunk();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            long v = c[z << 4 | x];
            boolean crown = Math.abs(x - 8) <= 2 && Math.abs(z - 8) <= 2;
            assertEquals(crown ? LandColumn.TREE : LandColumn.GROUND, LandColumn.kind(v));
            if (!crown) continue;
            assertEquals(70, LandColumn.ground(v));
            assertEquals(2, LandColumn.gap(v), "also in the column of the trunk, where no leaf hangs that low");
            assertEquals(LandTree.OAK, LandColumn.tree(v));
            assertEquals(x == 8 && z == 8, LandColumn.trunk(v));
        }
    }

    @Test
    void aSpruceHasRingsOfBranchesAndIsStillOneCrown() {
        World w = new World().line(3, 3, 70, 80, Blocks.SPRUCE_LOG).set(3, 80, 3, Blocks.SPRUCE_LEAVES).set(3, 81, 3, Blocks.SNOW);
        for (int y : new int[]{73, 76, 79}) w.set(4, y, 3, Blocks.SPRUCE_LEAVES);
        w.set(4, 80, 3, Blocks.SNOW);
        long[] c = w.chunk();
        long side = c[3 << 4 | 4], middle = c[3 << 4 | 3];
        assertEquals(80, LandColumn.top(side));
        assertEquals(3, LandColumn.gap(side));
        assertTrue(LandColumn.capped(side) && LandColumn.capped(middle));
        assertTrue(LandColumn.trunk(middle) && !LandColumn.trunk(side));
        assertEquals(3, LandColumn.gap(middle));
        assertEquals(LandTree.SPRUCE, LandColumn.tree(middle));
    }

    @Test
    void whatGrowsBelowACrownIsNotPartOfIt() {
        World w = new World();
        w.line(2, 2, 90, 93, Blocks.OAK_LEAVES).line(2, 2, 70, 72, Blocks.OAK_LEAVES); // a bush below a high tree
        w.line(4, 4, 85, 88, Blocks.OAK_LEAVES).set(4, 86, 4, Blocks.OAK_LOG); // a branch
        w.line(6, 6, 80, 83, Blocks.OAK_LEAVES).line(6, 6, 70, 80, Blocks.VINE); // vines hang down from it
        assertEquals(20, LandColumn.gap(w.read(2, 2)));
        assertEquals(93, LandColumn.top(w.read(2, 2)));
        assertEquals(15, LandColumn.gap(w.read(4, 4)));
        assertFalse(LandColumn.trunk(w.read(4, 4)));
        assertEquals(10, LandColumn.gap(w.read(6, 6)));
        // Leaves far above a valley hang there too. Higher than a tree can tell they float by themselves, and never go on down.
        w.ground = 40;
        assertEquals(50, LandColumn.gap(w.read(2, 2)) + (LandColumn.kind(w.read(2, 2)) == LandColumn.TREE ? 0 : 999));
        w.ground = 20;
        assertAdrift(w.read(2, 2), 93, 3, 20);
        // Over water too: a tree on an island in the sky, over the edge of it, and a lake far below.
        w.ground = 10;
        w.line(2, 2, 10, 14, Blocks.WATER);
        assertAdrift(w.read(2, 2), 93, 3, 14);
    }

    private static void assertAdrift(long c, int top, int thick, int below) {
        assertTrue(LandColumn.floating(c));
        assertEquals(top, LandColumn.top(c));
        assertEquals(thick, LandColumn.thick(c));
        assertEquals(below, LandColumn.ground(c));
    }
}
