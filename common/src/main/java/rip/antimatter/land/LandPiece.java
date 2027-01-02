package rip.antimatter.land;

import rip.antimatter.api.LandBridge;

/** One piece of land on the graphics card. Written by the render thread only. */
public final class LandPiece {
    /** Walls are told apart by side from this size on: below, one draw more costs more than the corners it saves. */
    private static final int SPLIT = 96;
    /** Bits 1 to 4: the neighbour on that side shows another level of detail, or none. */
    int skirts = 30;
    public final long key;
    final int level;
    /** World place and width in blocks. */
    final double x, z, width;
    volatile boolean ready;
    int page = -1, pages, count, low, high, wall;
    int[] starts;
    long used;
    /** The directions it lies in, for the eye of the last choice. */
    long directions = LandWindow.ALL;
    boolean covered;
    /** Other land stood before all of it at the last choice. */
    volatile boolean hidden;
    /** Real chunks stand in it or beside it: then the walls below its chunks' edges are drawn too. */
    boolean beside;
    // ---- while a shader pack draws: meshes in its hands, and where the corners of each chunk begin
    LandBridge.Mesh solid, water;
    int[] solidStarts, waterStarts, solidEdges;
    long bytes;

    LandPiece(long key) {
        this.key = key;
        level = LandKey.level(key);
        width = LandKey.width(level);
        x = LandKey.x(key) * width;
        z = LandKey.z(key) * width;
    }

    long piece() {
        return key;
    }

    void place(LandMesher.Mesh m, int page, int pages) {
        this.page = page;
        this.pages = pages;
        count = m.count();
        starts = m.starts();
        low = m.low();
        wall = m.wall();
        high = m.high();
        ready = true;
    }

    void place(LandMesher.Mesh m, LandVertices.Both corners, LandBridge.Painter to) {
        solid = upload(solid, corners.solid(), to);
        water = upload(water, corners.water(), to);
        solidStarts = corners.solid().starts();
        waterStarts = corners.water().starts();
        solidEdges = corners.solid().edges();
        bytes = (long) (corners.solid().count() + corners.water().count()) * LandVertices.BYTES;
        count = m.count();
        low = m.low();
        wall = m.wall();
        high = m.high();
        ready = true;
    }

    private static LandBridge.Mesh upload(LandBridge.Mesh old, LandVertices.Part p, LandBridge.Painter to) {
        if (p.count() == 0) {
            if (old != null) old.close();
            return null;
        }
        LandBridge.Mesh m = old != null ? old : to.mesh();
        m.upload(p.data(), p.count());
        return m;
    }

    void giveBack() {
        if (solid != null) solid.close();
        if (water != null) water.close();
        solid = water = null;
    }

    /** For a shader pack: all of it, or chunk by chunk what the game does not draw itself. */
    void draw(LandBridge.Draws to, boolean wet, LandMask mask, int eyeChunkX, int eyeChunkZ) {
        LandBridge.Mesh m = wet ? water : solid;
        if (m == null) return;
        int[] starts = wet ? waterStarts : solidStarts;
        int side = LandVertices.chunks(level), x0 = (int) x >> 4, z0 = (int) z >> 4, all = starts[side * side];
        if (side == 1 || Math.abs(x0 - eyeChunkX) >= LandMask.REACH - side || Math.abs(z0 - eyeChunkZ) >= LandMask.REACH - side) {
            to.mesh(m, (int) x, -2048, (int) z, 0, all);
            return;
        }
        int from = -1;
        for (int i = 0; i <= side * side; i++) {
            boolean show = i < side * side && !mask.hides(x0 + i % side, z0 + i / side);
            if (show && from < 0) from = starts[i];
            if (show || from < 0) continue;
            if (starts[i] > from) to.mesh(m, (int) x, -2048, (int) z, from, starts[i] - from);
            from = -1;
        }
        if (wet || solidEdges == null) return;
        // Beside a real chunk one looks through its water below the edge of the land.
        for (int i = 0, n = side * side; i < n; i++) {
            int cx = x0 + i % side, cz = z0 + i / side;
            if (mask.hides(cx, cz)) continue;
            for (int s = 0; s < 4; s++) {
                int first = solidEdges[s * n + i], end = solidEdges[s * n + i + 1];
                if (end > first && mask.hides(cx + (s == 2 ? -1 : s == 3 ? 1 : 0), cz + (s == 0 ? -1 : s == 1 ? 1 : 0))) to.mesh(m, (int) x, -2048, (int) z, first, end - first);
            }
        }
    }

    /** Only the sides that can face the eye. */
    void draw(LandList to, double eyeX, double eyeY, double eyeZ) {
        int at = page * LandMesher.PAGE;
        if (count < SPLIT) {
            to.add(at, at + (beside ? count : skirts != 0 ? starts[LandMesher.BORDERS] : eyeY < high ? starts[LandMesher.SKIRTS] : starts[LandMesher.DOWN]));
            return;
        }
        if (eyeY > low) to.add(at + starts[0], at + starts[1]);
        sides(to, at, 1, 30, eyeX, eyeZ);
        if (eyeY < high) to.add(at + starts[LandMesher.DOWN], at + starts[LandMesher.SKIRTS]);
        sides(to, at, LandMesher.SKIRTS, skirts, eyeX, eyeZ);
        if (beside) sides(to, at, LandMesher.BORDERS, 30, eyeX, eyeZ);
    }

    /** Four groups from {@code first} on: north, south, west, east. {@code which}: bits 1 to 4. */
    private void sides(LandList to, int at, int first, int which, double eyeX, double eyeZ) {
        if ((which & 2) != 0 && eyeZ < z + width) to.add(at + starts[first], at + starts[first + 1]);
        if ((which & 4) != 0 && eyeZ > z) to.add(at + starts[first + 1], at + starts[first + 2]);
        if ((which & 8) != 0 && eyeX < x + width) to.add(at + starts[first + 2], at + starts[first + 3]);
        if ((which & 16) != 0 && eyeX > x) to.add(at + starts[first + 3], at + starts[first + 4]);
    }
}
