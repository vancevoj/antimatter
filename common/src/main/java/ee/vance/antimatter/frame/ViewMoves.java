package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Log;

/**
 * frame.lessGarbage: the view area re-places only the section columns the camera's move gives a new place.
 *
 * <p>Each time the camera enters another section (also straight up or down), vanilla's {@code ViewArea.repositionCamera}
 * visits all of the view area's sections (15,000 at render distance 12) to compare each one's origin with the place the
 * camera now gives it: 1.7% of the render thread's Java time in flight, in one spike per crossing. A section's target
 * place depends only on its grid column and the camera's block column, so after a visit that left every section at its
 * target, and while no section has been moved since (every move goes through {@code setOrigin}, counted here) and the
 * area, its section array, its grid and the level's floor are the same, only columns whose target changed can differ:
 * none when the camera's block column is the same, one row or two when it crossed. Those are visited in vanilla's order
 * with vanilla's comparison, so the same sections are moved in the same order to the same places.
 */
public final class ViewMoves {
    /** Every RenderSection.setOrigin call (render thread). */
    public static long moves;
    private static volatile int state; // 0 unknown, 1 ours, -1 vanilla's

    private ViewMoves() {
    }

    public static boolean usable() {
        if (!Feature.FRAME_GARBAGE.on()) {
            return false;
        }
        int s = state;
        if (s == 0) {
            String hit = ForeignPatches.touching("net/minecraft/client/renderer/ViewArea", "repositionCamera");
            s = hit == null ? 1 : -1;
            if (hit != null) {
                Log.info("frame.lessGarbage: the view area's camera move stays vanilla's (" + hit + ")");
            }
            state = s;
        }
        return s > 0;
    }

    /** The grid as the walk sees it (the view area, or a test's table). */
    public interface Grid {
        int antimatter$index(int x, int y, int z);

        /** Moves the section at {@code index} to the place unless it is there already (vanilla's comparison). */
        void antimatter$place(int index, int x, int y, int z);
    }

    /** The first block of grid column {@code k}'s target place for the camera block column {@code c} (vanilla's formula). */
    static int target(int c, int k, int size) {
        int l = size * 16;
        int i1 = c - 8 - l / 2;
        return i1 + Math.floorMod(k * 16 - i1, l);
    }

    /** Vanilla's walk, restricted to the columns whose target differs between the old and the new camera column. */
    public static void move(Grid g, int sizeX, int sizeY, int sizeZ, int minY, int oldI, int oldJ, int i, int j) {
        boolean[] cx = new boolean[sizeX];
        boolean[] cz = new boolean[sizeZ];
        boolean any = false;
        for (int k = 0; k < sizeX; k++) {
            any |= cx[k] = target(oldI, k, sizeX) != target(i, k, sizeX);
        }
        for (int k1 = 0; k1 < sizeZ; k1++) {
            any |= cz[k1] = target(oldJ, k1, sizeZ) != target(j, k1, sizeZ);
        }
        if (!any) {
            return;
        }
        for (int k = 0; k < sizeX; k++) {
            int j1 = target(i, k, sizeX);
            for (int k1 = 0; k1 < sizeZ; k1++) {
                if (!cx[k] && !cz[k1]) {
                    continue;
                }
                int j2 = target(j, k1, sizeZ);
                for (int k2 = 0; k2 < sizeY; k2++) {
                    g.antimatter$place(g.antimatter$index(k, k2, k1), j1, minY + k2 * 16, j2);
                }
            }
        }
    }
}
