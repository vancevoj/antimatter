package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Feature;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LeafMaskTest {
    private static final int[][] STEP = {{0,-1,0},{0,1,0},{0,0,-1},{0,0,1},{-1,0,0},{1,0,0}};

    @Test void faceHookMatchesMinecraft() throws ReflectiveOperationException {
        var target = net.minecraft.world.level.block.Block.class.getDeclaredMethod("shouldRenderFace",
                net.minecraft.world.level.block.state.BlockState.class, net.minecraft.world.level.BlockGetter.class,
                net.minecraft.core.BlockPos.class, net.minecraft.core.Direction.class, net.minecraft.core.BlockPos.class);
        assertTrue(java.lang.reflect.Modifier.isStatic(target.getModifiers()));
        assertEquals(boolean.class, target.getReturnType());
    }

    @Test void defaults() {
        assertTrue(Feature.TERRAIN_FOG_CULL.defaultOn);
        assertTrue(Feature.LEAF_CULL.defaultOn);
    }

    @Test void leavesAreSeeThroughWhateverTheGraphicsModeIs() {
        assertTrue(LeafCulling.seeThrough(true));
        assertTrue(LeafCulling.seeThrough(false), "Fast graphics would draw opaque leaves");
    }

    @Test void eachOfThe64NeighbourPatternsOnlyHidesSharedSides() {
        for (int mask = 0; mask < 64; mask++) {
            int pattern = mask;
            int actual = LeafMask.shared(0, 0, 0, (x, y, z) -> {
                for (int i = 0; i < STEP.length; i++) {
                    int[] d = STEP[i];
                    if (x == d[0] && y == d[1] && z == d[2]) return (pattern & 1 << i) != 0;
                }
                throw new AssertionError("Read beyond the six neighbours");
            });
            assertEquals(pattern, actual);
        }
    }

    @Test void joinsAreSymmetricAcrossSectionBoundaries() {
        for (int i = 0; i < STEP.length; i++) {
            int[] d = STEP[i];
            int x = d[0] > 0 ? 15 : -16;
            int y = d[1] > 0 ? 15 : -16;
            int z = d[2] > 0 ? 15 : -16;
            LeafMask.Patch pair = (a, b, c) -> (a == x && b == y && c == z)
                    || (a == x + d[0] && b == y + d[1] && c == z + d[2]);
            assertEquals(1 << i, LeafMask.shared(x, y, z, pair));
            assertEquals(1 << (i ^ 1), LeafMask.shared(x + d[0], y + d[1], z + d[2], pair));
        }
    }

    @Test void hedgesAndCrownsRetainOnlyTheirOuterSurface() {
        for (int w : new int[]{1, 2, 3, 5, 17}) {
            LeafMask.Patch cube = (x, y, z) -> x >= 0 && y >= 0 && z >= 0 && x < w && y < w && z < w;
            int drawn = 0;
            for (int x = 0; x < w; x++) for (int y = 0; y < w; y++) for (int z = 0; z < w; z++) {
                drawn += 6 - Integer.bitCount(LeafMask.shared(x, y, z, cube));
            }
            assertEquals(6 * w * w, drawn);
        }
    }

    @Test void cuttingAnOpeningRestoresOnlyTheNewlyExposedFaces() {
        LeafMask.Patch gap = (x, y, z) -> x != 0 || y != 0 || z != 0;
        for (int i = 0; i < STEP.length; i++) {
            int[] d = STEP[i];
            assertEquals(63 ^ (1 << (i ^ 1)), LeafMask.shared(d[0], d[1], d[2], gap));
        }
        assertEquals(0, LeafMask.shared(0, 0, 0, (x, y, z) -> x != 0 && z != 0));
    }
}
