package ee.vance.antimatter.oled;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;

/**
 * The flood fill behind the sealed proof, free of game state so it can be tested on voxel worlds.
 *
 * <p>From the camera's block, every face neighbour that is {@link World#OPEN} joins the set; a {@link World#WALL}
 * stops it there (a full opaque cube whose face toward the set is drawn); {@link World#ESCAPE} (out of the world, an
 * unloaded chunk) means a sight line may leave, {@link World#UNKNOWN} (a block whose drawn mesh is not trusted) means
 * no proof. Any straight line from a point of the camera's block stays inside the set until it meets a wall: it
 * moves from block to block through shared faces (or, at measure zero, edges and corners, which the drawn faces of
 * the walls around them close as well).
 *
 * <p>The fill can run in slices ({@link #begin}, then {@link #step} with a time budget) so a large cave never costs
 * one long frame; the caller checks that nothing it read changed before it uses a finished fill.
 */
public final class OpenFill {
    public static final int SEALED = 0;
    public static final int ESCAPES = 1;
    public static final int GAVE_UP = 2;
    public static final int RUNNING = 3;

    /** What a block is for the fill. */
    public interface World {
        int OPEN = 0;
        int WALL = 1;
        int ESCAPE = 2;
        int UNKNOWN = 3;

        int at(int x, int y, int z);
    }

    // up last, so it is searched first (a stack): outdoors the fill leaves the world in a few hundred steps
    private static final int[] DX = {0, 0, 0, -1, 1, 0};
    private static final int[] DY = {-1, 0, 0, 0, 0, 1};
    private static final int[] DZ = {0, -1, 1, 0, 0, 0};

    /** What ended the last fill (for stats). */
    public String why = "";
    private final LongArrayList stack = new LongArrayList();
    private BlockBits open;
    private int cx;
    private int cy;
    private int cz;
    private int maxBlocks;
    private int maxDist;
    private int status = GAVE_UP;

    /** A whole fill at once (tests, small sets). */
    public int run(World w, int cx, int cy, int cz, BlockBits open, int maxBlocks, int maxDist) {
        int s = begin(w, cx, cy, cz, open, maxBlocks, maxDist);
        return s == RUNNING ? step(w, Long.MAX_VALUE) : s;
    }

    public int begin(World w, int cx, int cy, int cz, BlockBits open, int maxBlocks, int maxDist) {
        this.open = open;
        this.cx = cx;
        this.cy = cy;
        this.cz = cz;
        this.maxBlocks = maxBlocks;
        this.maxDist = maxDist;
        open.clear();
        stack.clear();
        int c = w.at(cx, cy, cz);
        if (c != World.OPEN) {
            why = c == World.WALL ? "gave up: camera inside a full block" : c == World.ESCAPE ? "camera outside the world" : "gave up: camera block not trusted";
            return status = c == World.ESCAPE ? ESCAPES : GAVE_UP;
        }
        open.add(cx, cy, cz);
        stack.add(BlockPos.asLong(cx, cy, cz));
        why = "filling";
        return status = RUNNING;
    }

    /** Continues the fill until it ends or {@code budgetNs} has passed. */
    public int step(World w, long budgetNs) {
        if (status != RUNNING) {
            return status;
        }
        long end = budgetNs == Long.MAX_VALUE ? Long.MAX_VALUE : System.nanoTime() + budgetNs;
        int n = 0;
        while (!stack.isEmpty()) {
            if ((++n & 127) == 0 && System.nanoTime() > end) {
                return RUNNING;
            }
            long p = stack.popLong();
            int x = BlockPos.getX(p);
            int y = BlockPos.getY(p);
            int z = BlockPos.getZ(p);
            for (int d = 0; d < 6; d++) {
                int nx = x + DX[d];
                int ny = y + DY[d];
                int nz = z + DZ[d];
                if (open.contains(nx, ny, nz)) {
                    continue;
                }
                if (Math.abs(nx - cx) > maxDist || Math.abs(ny - cy) > maxDist || Math.abs(nz - cz) > maxDist) {
                    why = "reaches further than " + maxDist + " blocks";
                    return status = ESCAPES;
                }
                int k = w.at(nx, ny, nz);
                if (k == World.WALL) {
                    continue;
                }
                if (k == World.ESCAPE) {
                    why = "a line can leave the drawn world";
                    return status = ESCAPES;
                }
                if (k == World.UNKNOWN) {
                    why = "gave up: a block in a mesh not drawn or not current";
                    return status = GAVE_UP;
                }
                open.add(nx, ny, nz);
                if (open.size() > maxBlocks) {
                    why = "gave up: more than " + maxBlocks + " open blocks";
                    return status = GAVE_UP;
                }
                stack.add(BlockPos.asLong(nx, ny, nz));
            }
        }
        why = "sealed";
        return status = SEALED;
    }

    public void abort() {
        status = GAVE_UP;
        stack.clear();
        why = "aborted";
    }
}
