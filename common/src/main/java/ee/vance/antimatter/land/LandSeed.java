package ee.vance.antimatter.land;

import java.util.Set;
import java.util.function.Supplier;

/**
 * Computes land nobody has been to. Only the surface is looked for, no chunk is generated. Close pieces ask for the
 * height every four blocks, where the game's own terrain is computed too, and put straight lines between them. Far ones
 * ask once for every column.
 */
public final class LandSeed implements LandStore.Maker {
    private static final int N = LandKey.SIZE;
    private final ThreadLocal<LandGround> ground;
    private final LandLook looks;

    public LandSeed(Supplier<LandGround> ground, LandLook looks) {
        this.ground = ThreadLocal.withInitial(ground);
        this.looks = looks;
    }

    @Override
    public void fill(long key, long[] columns) {
        LandGround g = ground.get();
        int level = LandKey.level(key), cell = 1 << level, x0 = LandKey.x(key) * (N << level), z0 = LandKey.z(key) * (N << level);
        // Heights and climate are asked for on a grid that is twice as wide as the columns (four blocks at least, as the game's own), and
        // the land goes in straight slopes between. Pieces beside each other ask at the same places, so they meet. Far away the rough shape
        // of the surface is enough; only high mountains are looked at exactly, their peaks are what one sees from afar.
        int step = Math.max(4, 2 * cell), n = N * cell / step + 1;
        boolean rough = level >= ROUGH;
        int[] heights = new int[n * n];
        LandGround.Climate[] climates = new LandGround.Climate[n * n];
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int near = i > 0 ? heights[j * n + i - 1] : j > 0 ? heights[(j - 1) * n] : LandGround.NONE, x = x0 + i * step, z = z0 + j * step;
                int y = rough ? g.rough(x, z, near) : g.height(x, z, near);
                if (rough && y > HIGH) y = g.height(x, z, y);
                heights[j * n + i] = y;
                climates[j * n + i] = g.climate(x, y == LandGround.NONE ? g.sea() : Math.max(y, g.sea()), z);
            }
        }
        spread(level, x0, z0, step, n, heights, climates, g.sea(), looks, columns);
    }

    /** Fills the columns that are 0 from a grid of heights and climates, {@code n} by {@code n} places {@code step} blocks apart. */
    static void spread(int level, int x0, int z0, int step, int n, int[] heights, LandGround.Climate[] climates, int sea, LandLook looks, long[] columns) {
        int cell = 1 << level, tree = -1;
        String biome = null;
        // A tree may stand a few blocks outside: there the slope at the edge goes on.
        LandTree.Around around = (x, z) -> {
            double u = (double) (x - x0) / step, v = (double) (z - z0) / step;
            int i = Math.clamp((int) Math.floor(u), 0, n - 2), j = Math.clamp((int) Math.floor(v), 0, n - 2), at = j * n + i;
            int least = Math.min(Math.min(heights[at], heights[at + 1]), Math.min(heights[at + n], heights[at + n + 1])), most = Math.max(Math.max(heights[at], heights[at + 1]), Math.max(heights[at + n], heights[at + n + 1]));
            if (least == LandGround.NONE || most - least > CLIFF * step) return LandGround.NONE;
            int y = between(heights, n, i, j, u - i, v - j);
            return y < sea ? LandGround.NONE : y;
        };
        for (int z = 0; z < N; z++) {
            for (int x = 0; x < N; x++) {
                int at = z * N + x;
                if (columns[at] != 0) continue;
                double u = (x * cell + cell * .5) / step, v = (z * cell + cell * .5) / step;
                int i = (int) u, j = (int) v, y = between(heights, n, i, j, u - i, v - j);
                LandGround.Climate c = climates[Math.min(n - 1, (int) (v + .5)) * n + Math.min(n - 1, (int) (u + .5))];
                if (y == LandGround.NONE) {
                    columns[at] = LandColumn.nothing();
                    continue;
                }
                LandLook.Biome look = looks.of(c.look());
                if (!c.look().equals(biome)) tree = LandTree.named(biome = c.look());
                long column = LandPaint.column(level, x0 + x * cell, z0 + z * cell, y, sea, c.water(), c.ice(), c.snow(), look, c.guess(), tree >= 0 || look == null ? tree : LandTree.coloured(look.tree()), around);
                if (c.snow() && y >= sea && LandColumn.kind(column) == LandColumn.GROUND && DRIFTS.contains(c.look())) column = LandColumn.markDrift(column);
                columns[at] = look == null && y >= sea ? LandColumn.markGuessed(column) : column;
            }
        }
    }

    /** Where the game lays whole blocks of snow. Everywhere else it is a layer. */
    private static final Set<String> DRIFTS = Set.of("minecraft:grove", "minecraft:ice_spikes", "minecraft:snowy_slopes", "minecraft:frozen_peaks", "minecraft:jagged_peaks");

    /** Ground that rises more than so many blocks in one is too steep for a tree. */
    private static final double CLIFF = 1.7;

    /** From this level on (columns of eight blocks) the rough shape is enough. */
    private static final int ROUGH = 3, HIGH = 110;

    static int between(int[] h, int n, int i, int j, double u, double v) {
        int a = h[j * n + i], b = h[j * n + i + 1], c = h[(j + 1) * n + i], d = h[(j + 1) * n + i + 1];
        if (a == LandGround.NONE || b == LandGround.NONE || c == LandGround.NONE || d == LandGround.NONE) return h[(v < .5 ? j : j + 1) * n + (u < .5 ? i : i + 1)];
        return (int) Math.round((a * (1 - u) + b * u) * (1 - v) + (c * (1 - u) + d * u) * v);
    }

    /**
     * Finds the ground in a column of density: from above in large steps to where nothing is solid any more, then down in
     * steps of eight blocks, the height of the game's own cells, and the last bit by a straight line as the game does.
     */
    public static int surface(Density density, int x, int z, int low, int high, int near) {
        int y = near == LandGround.NONE ? Math.min(high, 128) : Math.clamp(near + 24, low + 8, high);
        y = Math.floorDiv(y, 8) * 8;
        double here = density.at(x, y, z);
        while (here > 0 && y < high) here = density.at(x, y += 32, z);
        if (near == LandGround.NONE) {
            // Nothing is known yet: a mountain may stand above the first look.
            for (int up = y + 32; up <= high; up += 32) {
                double v = density.at(x, up, z);
                if (v > 0) {
                    y = up + 32;
                    here = density.at(x, y, z);
                }
            }
        }
        while (y > low) {
            double below = density.at(x, y - 8, z);
            if (below > 0) return here > 0 ? y : y - 8 + (int) Math.ceil(8 * below / (below - here));
            here = below;
            y -= 8;
        }
        return LandGround.NONE;
    }

    public interface Density {
        /** Above 0 is solid. */
        double at(int x, int y, int z);
    }
}
