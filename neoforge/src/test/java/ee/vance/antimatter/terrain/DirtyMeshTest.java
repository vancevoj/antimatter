package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class DirtyMeshTest {
    private record Mark(int x, int y, int z, boolean player, boolean range) {}

    @Test void enabledByDefaultAndHooksMatchMinecraft() throws ReflectiveOperationException {
        assertTrue(Feature.DIRTY_MESH.defaultOn);
        assertTrue(Feature.DIRTY_MESH.ownsGroup("dirtymesh"));
        LevelRenderer.class.getDeclaredMethod("setBlockDirty", BlockPos.class, boolean.class);
        LevelRenderer.class.getDeclaredMethod("setBlocksDirty", int.class, int.class, int.class, int.class, int.class, int.class);
        LevelRenderer.class.getDeclaredMethod("setSectionDirty", int.class, int.class, int.class);
        LevelRenderer.class.getDeclaredMethod("setSectionDirty", int.class, int.class, int.class, boolean.class);
        ViewArea.class.getDeclaredMethod("setDirty", int.class, int.class, int.class, boolean.class);
        RenderSection.class.getDeclaredMethod("setDirty", boolean.class);
    }

    /** Independent reference walk, retaining the first visit to each section. */
    private static void compare(int x0, int y0, int z0, int x1, int y1, int z1, boolean player, boolean range) {
        var expected = new LinkedHashSet<Mark>();
        for (int z = z0 - 1; z <= z1 + 1; z++) {
            for (int x = x0 - 1; x <= x1 + 1; x++) {
                for (int y = y0 - 1; y <= y1 + 1; y++) {
                    expected.add(new Mark(Math.floorDiv(x, 16), Math.floorDiv(y, 16), Math.floorDiv(z, 16), player, range));
                }
            }
        }
        List<Mark> visits = new ArrayList<>();
        assertTrue(DirtyMesh.mark((x, y, z, p, r) -> visits.add(new Mark(x, y, z, p, r)),
                x0, y0, z0, x1, y1, z1, player, range));
        assertEquals(List.copyOf(expected), visits);
    }

    @Test void everyLocalBlockIncludingNegativeFacesEdgesAndCorners() {
        for (int z = 16; z < 32; z++) for (int x = -32; x < -16; x++) for (int y = -64; y < -48; y++) {
            compare(x, y, z, x, y, z, (x & 1) == 0, false);
        }
    }

    @Test void expandedRangesKeepFirstVisitOrder() {
        Random random = new Random(168);
        for (int i = 0; i < 180; i++) {
            int x = random.nextInt(-80, 80), y = random.nextInt(-64, 320), z = random.nextInt(-80, 80);
            compare(x, y, z, x + random.nextInt(30), y + random.nextInt(24), z + random.nextInt(30), false, true);
        }
        compare(-30_000_000, -64, 29_999_984, -29_999_985, 319, 29_999_999, false, true);
    }

    @Test void consecutiveChangesStillReachLightHoldsAndUpgradePriority() {
        List<Mark> visits = new ArrayList<>();
        DirtyMesh.Target sink = (x, y, z, player, range) -> visits.add(new Mark(x, y, z, player, range));
        assertTrue(DirtyMesh.mark(sink, 8, 9, 10, 8, 9, 10, false, true));
        assertTrue(DirtyMesh.mark(sink, 8, 9, 10, 8, 9, 10, true, false));
        assertTrue(DirtyMesh.mark(sink, 8, 9, 10, 8, 9, 10, false, false));
        assertEquals(List.of(new Mark(0, 0, 0, false, true), new Mark(0, 0, 0, true, false),
                new Mark(0, 0, 0, false, false)), visits);
    }

    @Test void malformedOrOverflowingRangeDelegatesBeforeAnyMark() {
        DirtyMesh.Target sink = (x, y, z, p, r) -> fail("partial mark");
        assertFalse(DirtyMesh.mark(sink, 5, 2, 1, 4, 2, 1, false, true));
        assertFalse(DirtyMesh.mark(sink, 0, Integer.MIN_VALUE, 0, 0, 0, 0, false, true));
        assertFalse(DirtyMesh.mark(sink, 0, 0, 0, 0, 0, Integer.MAX_VALUE - 1, false, true));
    }

    @Test void arrivingColumnCannotDirtyTheOppositeEdge() {
        // A newly enabled chunk at x=2 marks its neighbours at every height. The grid ends at x=2.
        var original = new LinkedHashSet<Mark>();
        var filtered = new LinkedHashSet<Mark>();
        for (int sheet = -4; sheet < 20; sheet++) {
            for (int z = -1; z <= 1; z++) for (int x = 1; x <= 3; x++) for (int y = sheet - 1; y <= sheet + 1; y++) {
                int sx = Math.floorMod(x + 2, 5) - 2;
                int sy = Math.floorMod(y + 4, 24) - 4;
                Mark actual = new Mark(sx, sy, z, false, false);
                original.add(actual);
                if (!DirtyMesh.wrapped(x, y, z, sx * 16, sy * 16, z * 16)) filtered.add(actual);
            }
        }
        assertEquals(216, original.size());
        original.removeIf(m -> m.x == -2);
        assertEquals(144, filtered.size());
        assertEquals(original, filtered);
    }

    @Test void onlyTheOwningSlotReceivesEachMarkEvenAfterReposition() {
        // A wrapped view of 5 by 24 by 5 sections, with its centre crossing both world axes.
        for (int centre : new int[]{-24, -1, 0, 1, 13}) {
            int minX = centre - 2, minZ = -centre - 2;
            for (int z = -19; z <= 19; z++) for (int x = -33; x <= 33; x++) for (int y = -6; y <= 21; y++) {
                int ox = (minX + Math.floorMod(x - minX, 5)) * 16;
                int oy = (-4 + Math.floorMod(y + 4, 24)) * 16;
                int oz = (minZ + Math.floorMod(z - minZ, 5)) * 16;
                boolean resident = Math.abs(x - centre) <= 2 && Math.abs(z + centre) <= 2 && y >= -4 && y < 20;
                assertEquals(!resident, DirtyMesh.wrapped(x, y, z, ox, oy, oz));
            }
        }
        assertFalse(DirtyMesh.wrapped(8, 0, 0, 7, 0, 0), "custom unaligned placement stays vanilla");
        assertTrue(DirtyMesh.wrapped(1 << 28, 0, 0, 0, 0, 0), "block coordinate shift must not wrap");
    }
}
