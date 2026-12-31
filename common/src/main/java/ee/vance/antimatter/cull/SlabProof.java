package ee.vance.antimatter.cull;

import ee.vance.antimatter.mixin.cull.ViewAreaCullAccess;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;

/**
 * Proof that a box is hidden from the eye by terrain, at block resolution: some one-block-thick layer of blocks
 * (perpendicular to an axis, strictly between the eye and the box) is opaque and full ({@code isSolidRender}) over the
 * whole area where sight lines from the eye to the box cross it.
 *
 * <p>Why it is exact: every line from the eye to any point of the box crosses that layer; inside the layer it lies in
 * the covered area (the central projection of the box onto the layer's two planes is the convex hull of the projected
 * corners, so its bounding rectangle covers it); every block there is a full opaque cube. The eye is not inside such a
 * block, so the line enters the solid region through a face that borders a non-solid block, and vanilla draws every
 * such face. The covered blocks must also be in sections drawn this frame (in the visible list) whose mesh is current
 * (not dirty, compiled): a block placed a moment ago whose mesh is not rebuilt yet, or a section the terrain pass did
 * not draw, proves nothing. No proof, no cull.
 *
 * <p>Layers are tried where the sight cone is narrowest: next to the box, then next to the eye, at most
 * {@value #MAX_SLABS} from each end per axis and {@value #MAX_BLOCKS} blocks per layer.
 */
final class SlabProof {
    /** What the proof asks of the world: a full opaque cube, in a mesh drawn this frame and current. */
    interface Blocks {
        boolean solidAndDrawn(int x, int y, int z);

        /** The eye's own block is a full opaque cube. */
        boolean solid(int x, int y, int z);
    }

    static final int MAX_SLABS = 6;
    static final int MAX_BLOCKS = 48;
    private static final double EPS = 1.0E-4;

    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final double[] eye = new double[3];
    private final double[] lo = new double[3];
    private final double[] hi = new double[3];
    /** The block a layer test looks at, by axis (shared by this proof's layer tests, which never nest). */
    private final int[] cell = new int[3];
    /**
     * A layer to try first (axis, or -1 for none, and its coordinate): the one that proved the same box hidden last
     * time. It is tried only when it is one of the layers the search below would try anyway, so the answer is the
     * same; a hidden thing seen from a moving eye is usually proven again by the same wall in one layer test.
     */
    int hintAxis = -1;
    int hintLayer;
    // If the middle walk won last time, try that search first. This never reuses an old answer.
    static final int MIDDLE = 3;
    /** Near-end axis, MIDDLE for the centre ray, or -1 if every search failed. */
    int wonAxis = -1;
    int wonLayer;
    ClientLevel level;
    ViewAreaCullAccess viewArea;
    int[] stamp;
    int pass;
    // stats
    long blocksRead;
    private SectionRenderDispatcher.RenderSection lastOk;
    private int lastX, lastY, lastZ;

    private static final class Routing {
        static final boolean STANDARD = ee.vance.antimatter.core.ForeignPatches.touching(
                "net.minecraft.client.renderer.ViewArea", "getRenderSectionAt") == null;
    }
    private final Blocks game = new Blocks() {
        @Override
        public boolean solidAndDrawn(int x, int y, int z) {
            pos.set(x, y, z);
            // The vanilla lookup is constant for the whole section. Reuse only within this one box proof.
            // Every actual block state and solid test is still live, including dynamic modded states.
            int sx = x >> 4, sy = y >> 4, sz = z >> 4;
            if (lastOk == null || sx != lastX || sy != lastY || sz != lastZ || !Routing.STANDARD
                    || !net.minecraft.client.renderer.ViewArea.class.equals(viewArea.getClass())) {
                SectionRenderDispatcher.RenderSection rs = viewArea.antimatter$sectionAt(pos);
                if (!drawnAndCurrent(rs, sx, sy, sz)) {
                    return false;
                }
                lastX = sx;
                lastY = sy;
                lastZ = sz;
                lastOk = rs;
            }
            blocksRead++;
            return level.getBlockState(pos).isSolidRender(level, pos);
        }

        @Override
        public boolean solid(int x, int y, int z) {
            pos.set(x, y, z);
            return level.getBlockState(pos).isSolidRender(level, pos);
        }
    };
    private Blocks blocks = game;

    boolean hidden(double ex, double ey, double ez, AABB box) {
        lastOk = null;
        return hidden(ex, ey, ez, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, game);
    }

    /** The proof against any source of blocks (the game's, or a test world). */
    boolean hidden(double ex, double ey, double ez, double x0, double y0, double z0, double x1, double y1, double z1, Blocks world) {
        blocks = world;
        eye[0] = ex;
        eye[1] = ey;
        eye[2] = ez;
        lo[0] = x0;
        lo[1] = y0;
        lo[2] = z0;
        hi[0] = x1;
        hi[1] = y1;
        hi[2] = z1;
        wonAxis = -1;
        // an eye inside a full block (spectator in a wall) sees through it: no proof from there
        if (blocks.solid(Mth.floor(ex), Mth.floor(ey), Mth.floor(ez))) {
            return false;
        }
        int h = hintAxis;
        if (h == MIDDLE && middle()) {
            return true;
        }
        if (h >= 0 && h < 3 && nearEnd(h, hintLayer) && solidSlab(h, hintLayer)) {
            wonAxis = h;
            wonLayer = hintLayer;
            return true; // the search below tries this layer too: it would have answered true
        }
        for (int a = 0; a < 3; a++) {
            double e = eye[a];
            int from;
            int to;
            if (e < lo[a]) {
                from = Mth.ceil(e);            // slab [i, i+1] with i >= eye
                to = Mth.floor(lo[a]) - 1;     // and i+1 <= box
            } else if (e > hi[a]) {
                from = Mth.ceil(hi[a]);        // i >= box
                to = Mth.floor(e) - 1;         // i+1 <= eye
            } else {
                continue;
            }
            // the sight cone is narrowest at both ends: layers next to the box, then layers next to the eye
            boolean boxLow = e > hi[a];
            for (int n = 0; n < MAX_SLABS && from + n <= to; n++) {
                int i = boxLow ? from + n : to - n;
                if (solidSlab(a, i)) {
                    wonAxis = a;
                    wonLayer = i;
                    return true;
                }
            }
            for (int n = 0; n < MAX_SLABS && from + MAX_SLABS + n <= to; n++) {
                int i = boxLow ? to - n : from + n;
                if (solidSlab(a, i)) {
                    wonAxis = a;
                    wonLayer = i;
                    return true;
                }
            }
        }
        return h != MIDDLE && middle();
    }

    /** Whether the search above tries layer {@code i} on axis {@code a} for the current eye and box. */
    private boolean nearEnd(int a, int i) {
        double e = eye[a];
        int from;
        int to;
        if (e < lo[a]) {
            from = Mth.ceil(e);
            to = Mth.floor(lo[a]) - 1;
        } else if (e > hi[a]) {
            from = Mth.ceil(hi[a]);
            to = Mth.floor(e) - 1;
        } else {
            return false;
        }
        if (i < from || i > to) {
            return false;
        }
        boolean boxLow = e > hi[a];
        // first loop: MAX_SLABS layers from the box's end; second loop: MAX_SLABS layers from the eye's end, starting
        // only past the first MAX_SLABS (from + MAX_SLABS + n <= to)
        int fromBox = boxLow ? i - from : to - i;
        if (fromBox < MAX_SLABS) {
            return true;
        }
        int fromEye = boxLow ? to - i : i - from;
        return fromEye < MAX_SLABS && from + MAX_SLABS + fromEye <= to;
    }

    /**
     * Walls in the middle (a hill between the player and a far mob): walk the voxels on the line from the box's centre
     * to the eye; a full block on it is a candidate, and the layers through it (on each axis that separates eye and
     * box) get the full layer test. At most {@value #MAX_STEPS} steps and {@value #MAX_CANDIDATES} candidates.
     */
    private boolean middle() {
        double cx = (lo[0] + hi[0]) * 0.5;
        double cy = (lo[1] + hi[1]) * 0.5;
        double cz = (lo[2] + hi[2]) * 0.5;
        double dx = eye[0] - cx;
        double dy = eye[1] - cy;
        double dz = eye[2] - cz;
        int x = Mth.floor(cx);
        int y = Mth.floor(cy);
        int z = Mth.floor(cz);
        int ex = Mth.floor(eye[0]);
        int ey = Mth.floor(eye[1]);
        int ez = Mth.floor(eye[2]);
        int sx = dx > 0 ? 1 : -1;
        int sy = dy > 0 ? 1 : -1;
        int sz = dz > 0 ? 1 : -1;
        double tdx = dx == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dx);
        double tdy = dy == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dy);
        double tdz = dz == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dz);
        double tx = dx == 0 ? Double.POSITIVE_INFINITY : ((sx > 0 ? x + 1 - cx : cx - x) * tdx);
        double ty = dy == 0 ? Double.POSITIVE_INFINITY : ((sy > 0 ? y + 1 - cy : cy - y) * tdy);
        double tz = dz == 0 ? Double.POSITIVE_INFINITY : ((sz > 0 ? z + 1 - cz : cz - z) * tdz);
        int candidates = 0;
        for (int step = 0; step < MAX_STEPS; step++) {
            if (tx <= ty && tx <= tz) {
                x += sx;
                tx += tdx;
            } else if (ty <= tz) {
                y += sy;
                ty += tdy;
            } else {
                z += sz;
                tz += tdz;
            }
            if (x == ex && y == ey && z == ez) {
                return false;
            }
            if (!blocks.solid(x, y, z)) {
                continue;
            }
            if (++candidates > MAX_CANDIDATES) {
                return false;
            }
            for (int a = 0; a < 3; a++) {
                int i = a == 0 ? x : a == 1 ? y : z;
                boolean between = eye[a] < lo[a] ? (i >= eye[a] && i + 1 <= lo[a]) : eye[a] > hi[a] && (i >= hi[a] && i + 1 <= eye[a]);
                if (between && solidSlab(a, i)) {
                    wonAxis = MIDDLE;
                    wonLayer = 0;
                    return true;
                }
            }
        }
        return false;
    }

    static final int MAX_STEPS = 128;
    static final int MAX_CANDIDATES = 6;

    /** Every block of layer {@code a = i} that a sight line to the box can cross is a full opaque cube in a current, drawn section. */
    private boolean solidSlab(int a, int i) {
        int u = (a + 1) % 3;
        int v = (a + 2) % 3;
        // All ratios are nonnegative. The two extreme ratios come from the nearest plane and
        // farthest face, and vice versa. Each projected coordinate is monotone between them.
        double near = ratio(eye[a], lo[a], hi[a], i, false);
        double far = ratio(eye[a], lo[a], hi[a], i, true);
        int u0 = projected(eye[u], lo[u], near, far, false);
        int u1 = projected(eye[u], hi[u], near, far, true);
        int v0 = projected(eye[v], lo[v], near, far, false);
        int v1 = projected(eye[v], hi[v], near, far, true);
        if ((long) (u1 - u0 + 1) * (v1 - v0 + 1) > MAX_BLOCKS) {
            return false;
        }
        int[] c = this.cell;
        c[a] = i;
        for (int bu = u0; bu <= u1; bu++) {
            for (int bv = v0; bv <= v1; bv++) {
                c[u] = bu;
                c[v] = bv;
                if (!blocks.solidAndDrawn(c[0], c[1], c[2])) {
                    return false;
                }
            }
        }
        return true;
    }

    static double ratio(double eye, double lo, double hi, int slab, boolean far) {
        boolean upperPlane = (eye < lo) == far;
        return ((upperPlane ? slab + 1.0 : slab) - eye) / ((upperPlane ? lo : hi) - eye);
    }

    static int projected(double eye, double edge, double near, double far, boolean upper) {
        double t = (edge > eye) == upper ? far : near;
        return Mth.floor((eye + t * (edge - eye)) + (upper ? EPS : -EPS));
    }

    private boolean drawnAndCurrent(SectionRenderDispatcher.RenderSection rs, int sx, int sy, int sz) {
        if (rs == null) {
            return false;
        }
        BlockPos o = rs.getOrigin();
        if (o.getX() != sx << 4 || o.getY() != sy << 4 || o.getZ() != sz << 4) {
            return false;
        }
        if (rs.index >= stamp.length || stamp[rs.index] != pass) {
            return false; // not drawn this frame
        }
        if (rs.isDirty() || rs.getCompiled() == SectionRenderDispatcher.CompiledSection.UNCOMPILED) {
            return false;
        }
        // the drawn mesh was built by a task made after the last block change in the section
        CullSection cs = (CullSection) rs;
        return cs.antimatter$publishedSeq() > cs.antimatter$dirtySeq();
    }
}
