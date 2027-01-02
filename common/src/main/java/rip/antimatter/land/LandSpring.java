package rip.antimatter.land;

import java.util.ArrayList;
import java.util.List;

/** An exposed cliff spring on the raw surface. Trace the downhill routes once on
 * the worker. No liquid ticks, world chunks or updates are involved. */
final class LandSpring {
    private static final int[] DX = {1, -1, 0, 0}, DZ = {0, 0, 1, -1};
    private static final int REACH = 24, SIDE = REACH * 2 + 1;
    private static final int CLOSED = 512;
    private final int x, z;
    private final boolean lava;
    private final List<Drop> stream = new ArrayList<>();

    private static final class Drop {
        final int x, z, floor;
        int top;
        Drop(int x, int z, int floor, int top) {
            this.x = x;
            this.z = z;
            this.floor = floor;
            this.top = top;
        }
    }

    private LandSpring(int x, int z, boolean lava) {
        this.x = x;
        this.z = z;
        this.lava = lava;
    }

    private static int surface(LandSeed land, int x, int z) {
        long c = land.surface(x, z);
        if (LandColumn.kind(c) != LandColumn.GROUND) return CLOSED;
        return LandColumn.top(c);
    }

    // An outlet on a ledge is exposed to the sky even when there is
    // another valley below that ledge. Never count the void as a wall.
    private static int rock(LandSeed land, int x, int y, int z) {
        long c = land.surface(x, z);
        if (LandColumn.kind(c) != LandColumn.GROUND) return CLOSED;
        int top = LandColumn.top(c);
        return LandColumn.floating(c) && y < top - LandColumn.thick(c) ? CLOSED : top;
    }

    static LandSpring find(LandSeed land, int x, int y, int z, boolean lava) {
        if (y < 64) return null;
        // Require a rock roof, three walls and just one exposed exit. The terrain
        // step omits caves and the exact depth of the soil. Err on the side of rock.
        int roof = rock(land, x, y - 1, z);
        if (roof < y + 5 || roof == CLOSED) return null;
        int exit = -1;
        for (int d = 0; d < 4; d++) {
            int h = rock(land, x + DX[d], y, z + DZ[d]);
            if (h == CLOSED || h > y && h < y + 4) return null;
            if (h <= y) {
                if (exit != -1) return null;
                exit = d;
            }
        }
        if (exit < 0) return null;
        LandSpring spring = new LandSpring(x, z, lava);
        Path path = spring.new Path(land);
        path.flow(x + DX[exit], z + DZ[exit], y, lava ? 2 : 1);
        return spring.stream.isEmpty() ? null : spring;
    }

    /** Temporary scratch space for this one fall. Only the compact result survives. */
    private final class Path {
        final LandSeed land;
        final short[] heights = new short[SIDE * SIDE];
        final byte[] strength = new byte[SIDE * SIDE];
        final Drop[] cells = new Drop[SIDE * SIDE];

        Path(LandSeed land) {
            this.land = land;
        }

        int height(int a, int b) {
            if (Math.abs(a - x) > REACH || Math.abs(b - z) > REACH) return CLOSED;
            int i = (b - z + REACH) * SIDE + a - x + REACH;
            if (heights[i] == 0) heights[i] = (short)surface(land, a, b);
            return heights[i];
        }

        // On level ground prefer the shortest route to a drop, splitting at ties.
        int cost(int a, int b, int floor, int from, int left) {
            int h = height(a, b);
            if (h > floor) return CLOSED;
            if (h < floor) return 0;
            int best = 8;
            if (left > 0) for (int d = 0; d < 4; d++) if (d != (from ^ 1))
                best = Math.min(best, 1 + cost(a + DX[d], b + DZ[d], floor, d, left - 1));
            return best;
        }

        void flow(int a, int b, int y, int spent) {
            int floor = height(a, b);
            if (floor > y || floor < 60 || stream.size() >= 384) return;
            int i = (b - z + REACH) * SIDE + a - x + REACH;
            Drop drop = cells[i];
            if (drop == null) {
                cells[i] = drop = new Drop(a, b, floor, y + 1);
                stream.add(drop);
            } else drop.top = Math.max(drop.top, y + 1);
            if (floor < y) spent = 0;
            if (strength[i] >= 8 - spent) return;
            strength[i] = (byte)(8 - spent);
            int next = floor < y ? 1 : spent + (lava ? 2 : 1);
            if (next > 7) return;
            int best = CLOSED, directions = 0;
            for (int d = 0; d < 4; d++) {
                int c = cost(a + DX[d], b + DZ[d], floor, d, lava ? 2 : 4);
                if (c == CLOSED || c > best) continue;
                if (c < best) directions = 0;
                best = c;
                directions |= 1 << d;
            }
            for (int d = 0; d < 4; d++) if ((directions & 1 << d) != 0)
                flow(a + DX[d], b + DZ[d], floor, next);
        }
    }

    long[] paint(int ox, int oz, long[] columns, boolean[] reserved, int tint) {
        for (Drop d : stream) {
            if (d.x < ox || d.x > ox + 15 || d.z < oz || d.z > oz + 15) continue;
            int i = (d.z - oz) * 16 + d.x - ox;
            if (reserved[i]) continue;
            long liquid = lava ? LandColumn.of(LandColumn.GROUND, d.top, d.top, 0xf57812, 15, false)
                    : LandColumn.water(d.top, d.floor, tint, 0, LandPaint.bed(0x827f7e));
            if (LandColumn.floating(columns[i])) {
                // Leave the shelf and every lower floor in place. The stream
                // fits in its own layer or we keep the unmodified rock.
                int layers = 1;
                while (LandStack.at(columns, 256, i, layers) != 0) layers++;
                if (layers >= LandStack.MOST || d.top - d.floor > LandColumn.MOST_THICK) continue;
                if (lava) liquid = LandColumn.floating(liquid, d.floor, d.top - d.floor);
                if (columns.length == layers * 256)
                    columns = java.util.Arrays.copyOf(columns, columns.length + 256);
                for (int k = layers * 256 + i; k > i; k -= 256) columns[k] = columns[k - 256];
            }
            columns[i] = liquid;
            reserved[i] = true;
        }
        return columns;
    }
}
