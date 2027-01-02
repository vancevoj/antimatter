package rip.antimatter.land;

import java.util.Set;
import java.util.function.Supplier;

/**
 * Computes land nobody has been to. Only what can be seen from outside is looked for, no chunk is generated. Close pieces are shaped as the
 * game shapes its terrain ({@link LandShape}), with overhangs and islands. Far ones, and worlds that only tell heights, ask for the height on
 * a grid and put straight lines between.
 */
public final class LandSeed implements LandStore.Maker {
    private static final int N = LandKey.SIZE;
    private final ThreadLocal<LandGround> ground;
    private final LandLook looks;

    public LandSeed(Supplier<LandGround> ground, LandLook looks) {
        this.ground = ThreadLocal.withInitial(ground);
        this.looks = looks;
    }

    /** Up to this level land has its exact form. */
    static final int EXACT = 3;
    /** Up to this level (columns of four blocks) the game is asked what lies on top of every column. In wider ones it would be one block for many: there the mean of the biome is closer. */
    private static final int COVERED = 2;
    /** From this level on (columns of four blocks) corners twice as far apart as the columns are wide are enough. */
    private static final int WIDE = 2;
    /** Ground that rises so many blocks in four is a cliff, and no tree stands at its edge. Less is a slope, and trees grow on those as they do in the game. */
    private static final int STEEP = 12;

    /** For exact land: its form, the heights of its surface around the piece and what is at one place. */
    private static final class Form {
        LandGround.Solid of;
        LandShape shape;
        int x, z, n;
        int[] surface = new int[0];
        final int[] tops = new int[LandShape.MOST], unders = new int[LandShape.MOST];

        void look(LandGround.Solid solid, int x0, int z0, int size, int level) {
            if (of != solid) {
                of = solid;
                shape = new LandShape(solid.density(), solid.tall(), solid.low(), solid.high());
            }
            // One cell around the piece is looked at too: light comes in from there, and trees stand there that reach over it.
            int margin = level < WIDE ? solid.wide() : Math.max(solid.wide(), 2 << level);
            x = x0 - margin;
            z = z0 - margin;
            n = size + 2 * margin;
            shape.look(x, z, n / margin + 1, margin);
            if (surface.length < n * n) surface = new int[n * n];
            java.util.Arrays.fill(surface, 0, n * n, UNKNOWN);
        }

        /** The height of the surface at a block's place. Outside it is that of the nearest place that is known. */
        int top(int bx, int bz) {
            int i = rip.antimatter.plain.Old.clamp(bx - x, 0, n - 1), j = rip.antimatter.plain.Old.clamp(bz - z, 0, n - 1), at = j * n + i;
            if (surface[at] == UNKNOWN) surface[at] = shape.column(x + i, z + j, tops, unders) == 0 ? LandGround.NONE : tops[0];
            return surface[at];
        }

        private static final int UNKNOWN = Integer.MAX_VALUE;
    }

    private final ThreadLocal<Form> forms = ThreadLocal.withInitial(Form::new);

    @Override
    public long[] make(long key, long[] columns) {
        LandGround.Solid solid = LandKey.level(key) > EXACT ? null : ground.get().solid();
        if (solid != null) return exact(key, columns, ground.get(), solid);
        heights(key, columns);
        return columns;
    }

    /** Only what one sees from above. */
    @Override
    public void fill(long key, long[] columns) {
        long[] made = make(key, columns);
        if (made != columns) System.arraycopy(made, 0, columns, 0, LandKey.COLUMNS);
    }

    private long[] exact(long key, long[] columns, LandGround g, LandGround.Solid solid) {
        Form form = forms.get();
        int level = LandKey.level(key), cell = 1 << level, x0 = LandKey.x(key) * (N << level), z0 = LandKey.z(key) * (N << level), sea = g.sea();
        form.look(solid, x0, z0, N << level, level);
        LandGround.Cover cover = level > COVERED ? null : g.cover();
        if (cover != null) cover.begin(form::top);
        int step = Math.max(4, 2 * cell), n = N * cell / step + 1, tree = -1;
        LandGround.Climate[] climates = new LandGround.Climate[n * n];
        LandTree.Around around = (x, z) -> {
            int y = form.top(x, z), a = form.top(x - 2, z), b = form.top(x + 2, z), c = form.top(x, z - 2), d = form.top(x, z + 2);
            int least = Math.min(y, Math.min(Math.min(a, b), Math.min(c, d))), most = Math.max(y, Math.max(Math.max(a, b), Math.max(c, d)));
            return y < sea || least == LandGround.NONE || most - least > STEEP ? LandGround.NONE : y;
        };
        long[] floors = new long[LandStack.MOST];
        int[] tops = new int[LandShape.MOST], unders = new int[LandShape.MOST];
        String biome = null;
        for (int z = 0; z < N; z++) {
            for (int x = 0; x < N; x++) {
                int at = z * N + x, bx = x0 + x * cell, bz = z0 + z * cell;
                if (columns[at] != 0) continue;
                int count = form.shape.column(bx + cell / 2, bz + cell / 2, tops, unders);
                if (count == 0) {
                    columns[at] = LandColumn.nothing();
                    continue;
                }
                int i = Math.min(n - 1, (x * cell + cell / 2 + step / 2) / step), j = Math.min(n - 1, (z * cell + cell / 2 + step / 2) / step);
                LandGround.Climate c = cover != null ? cover.climate(bx + cell / 2, Math.max(tops[0], sea), bz + cell / 2) : climates[j * n + i];
                boolean berg = false;
                if (cover != null) {
                    int up = cover.raise(bx + cell / 2, bz + cell / 2, tops[0]);
                    berg = up > tops[0] && tops[0] < sea;
                    tops[0] = up;
                }
                if (c == null) {
                    int y = form.top(x0 + i * step, z0 + j * step);
                    climates[j * n + i] = c = g.climate(x0 + i * step, y == LandGround.NONE ? sea : Math.max(y, sea), z0 + j * step);
                }
                LandLook.Biome look = looks.of(c.look());
                if (!c.look().equals(biome)) tree = LandTree.named(biome = c.look());
                int kind = tree >= 0 || look == null ? tree : LandTree.coloured(look.tree()), made = 0;
                for (int k = 0; k < count; k++) {
                    int y = tops[k];
                    // What is under water, and what hangs so low over the next thing that no air is seen, stands on the ground.
                    while (k < count - 1 && (y < sea || unders[k] - Math.max(tops[k + 1], sea) < LandReader.ROOM)) k++;
                    boolean last = k == count - 1;
                    int on = cover == null ? LandGround.Cover.UNKNOWN : cover.at(bx + cell / 2, y, bz + cell / 2, Math.max(1, last ? THICK : y - unders[k]), berg);
                    long v = paint(level, bx, bz, y, sea, c, look, kind, made == 0 && !berg ? around : NOWHERE, on);
                    if (last) {
                        floors[made++] = made == 1 ? v : LandColumn.dim(v, dim(form, bx + cell / 2, bz + cell / 2, LandColumn.under(floors[made - 2])));
                        break;
                    }
                    if (LandColumn.kind(v) == LandColumn.TREE) {
                        floors[made++] = v;
                        v = paint(level, bx, bz, y, sea, c, look, kind, NOWHERE, on);
                    }
                    made = LandStack.hang(floors, made, v, unders[k], Math.max(tops[k + 1], sea), count - 1 - k);
                }
                columns = LandStack.put(columns, LandKey.COLUMNS, at, floors, made);
            }
        }
        return columns;
    }

    /** What was seen keeps its height and its look. Below it goes what the game has made there, if its surface is the one that was seen. */
    @Override
    public long[] hang(long key, long[] columns) {
        LandGround g = ground.get();
        LandGround.Solid solid = LandKey.level(key) > EXACT ? null : g.solid();
        if (solid == null) return columns;
        int level = LandKey.level(key), cell = 1 << level, x0 = LandKey.x(key) * (N << level), z0 = LandKey.z(key) * (N << level);
        long[] made = null, floors = new long[LandStack.MOST];
        for (int i = 0; i < LandKey.COLUMNS; i++) {
            long v = columns[i];
            if (!LandColumn.guessed(v) || !LandColumn.seen(v) || !LandColumn.solid(v) || LandColumn.floating(v) || LandColumn.kind(v) == LandColumn.WATER) continue;
            if (made == null) made = exact(key, new long[LandKey.COLUMNS], g, solid);
            int k = LandColumn.kind(made[i]) == LandColumn.TREE ? LandKey.COLUMNS + i : i, n = 0;
            long hangs = k < made.length ? made[k] : 0;
            if (!LandColumn.floating(hangs) || Math.abs(LandColumn.top(hangs) - LandColumn.base(v)) > 2 + cell) continue;
            if (LandColumn.kind(v) == LandColumn.TREE) floors[n++] = v;
            else hangs = LandColumn.floating(v, LandColumn.ground(hangs), LandColumn.top(v) - LandColumn.under(hangs));
            floors[n++] = hangs;
            for (k += LandKey.COLUMNS; k < made.length && made[k] != 0 && n < LandStack.MOST; k += LandKey.COLUMNS) floors[n++] = made[k];
            if (LandColumn.floating(floors[n - 1])) continue;
            for (int f = 0; f < n; f++) floors[f] = LandColumn.sure(LandColumn.markSeen(floors[f]));
            columns = LandStack.put(columns, LandKey.COLUMNS, i, floors, n);
        }
        return columns;
    }

    /** So far away light is looked for, from a place below something: in the game it gets weaker by one of fifteen steps with every block. */
    private static final int[] LIGHT = {1, 2, 4, 6, 8, 11};

    /** How dark it is below a ceiling: as far as it is to the next place where the land is lower than that. */
    private static int dim(Form form, int x, int z, int ceiling) {
        for (int away : LIGHT) {
            int near = away * 3 / 4;
            if (form.top(x - away, z) < ceiling || form.top(x + away, z) < ceiling || form.top(x, z - away) < ceiling || form.top(x, z + away) < ceiling
                    || form.top(x - near, z - near) < ceiling || form.top(x + near, z - near) < ceiling || form.top(x - near, z + near) < ceiling || form.top(x + near, z + near) < ceiling)
                return LandColumn.dimmed(15 - away);
        }
        return 3;
    }

    private static final LandTree.Around NOWHERE = (x, z) -> LandGround.NONE;

    /** The land goes on far below its surface. */
    private static final int THICK = 64;

    /** @param on what lies on top ({@link LandGround.Cover#at}) */
    private static long paint(int level, int x, int z, int y, int sea, LandGround.Climate c, LandLook.Biome look, int tree, LandTree.Around around, int on) {
        long column = LandPaint.column(level, x, z, y, sea, c.water(), c.ice(), c.snow(), look, c.guess(), tree, around);
        if (on != LandGround.Cover.UNKNOWN && LandColumn.kind(column) != LandColumn.TREE) {
            if ((on & LandGround.Cover.WET) != 0 && !c.ice()) return LandColumn.water(y, y - 1, c.water(), 0, LandPaint.bed(on & 0xFFFFFF));
            if (y < sea) return c.ice() ? column : LandColumn.water(sea, y, c.water(), 0, LandPaint.bed(on & 0xFFFFFF));
            boolean block = (on & LandGround.Cover.SNOW) != 0, layer = c.snow() && (on & LandGround.Cover.BARE) == 0;
            // A layer of snow counts as a block, as it does where somebody has been.
            if (block || layer) column = LandColumn.of(LandColumn.GROUND, layer ? y + 1 : y, layer ? y + 1 : y, LandPaint.SNOW, 0, block ? look == null || look.grassy() > .4 : (on & LandGround.Cover.EARTH) != 0);
            else column = LandColumn.of(LandColumn.GROUND, y, y, on & 0xFFFFFF, 0, (on & LandGround.Cover.GRASSY) != 0);
            if (block) column = LandColumn.markDrift(column);
            if ((block || layer) && (on & LandGround.Cover.DEEP) != 0) column = LandColumn.markIcy(column);
            return look == null ? LandColumn.markGuessed(column) : column;
        }
        if (c.snow() && y >= sea && LandColumn.kind(column) == LandColumn.GROUND && DRIFTS.contains(c.look())) column = LandColumn.markDrift(column);
        return look == null && y >= sea ? LandColumn.markGuessed(column) : column;
    }

    private void heights(long key, long[] columns) {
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
            int i = rip.antimatter.plain.Old.clamp((int) Math.floor(u), 0, n - 2), j = rip.antimatter.plain.Old.clamp((int) Math.floor(v), 0, n - 2), at = j * n + i;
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
                columns[at] = paint(level, x0 + x * cell, z0 + z * cell, y, sea, c, look, tree >= 0 || look == null ? tree : LandTree.coloured(look.tree()), around, LandGround.Cover.UNKNOWN);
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
        int y = near == LandGround.NONE ? Math.min(high, 128) : rip.antimatter.plain.Old.clamp(near + 24, low + 8, high);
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
