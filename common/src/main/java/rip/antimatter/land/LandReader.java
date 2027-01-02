package rip.antimatter.land;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.IdentityHashMap;

/**
 * Reads the look of a chunk from above. This runs on the workers: a block's place in memory is read whole, so the worst that
 * can happen while the game changes the chunk is a block from a moment ago, or a palette that grows right now (then the
 * chunk is read again a little later).
 */
final class LandReader {
    private static final int DEEPEST = 24, SNOW = 8, ICE = 6;
    /** A branch of a tree with so much air below it is no ground. */
    private static final int THIN = 4, HIGH = 9;
    /** So many blocks of air below something are seen as air. Less belongs to what is around it. */
    static final int ROOM = 3;
    /** Where a chunk is looked through for air below its surface when all of it is high up: in the middle of a large island nothing else tells that it is one. */
    private static final int[] PROBES = {2 << 4 | 2, 2 << 4 | 13, 13 << 4 | 2, 13 << 4 | 13};
    /** Leaves with so much air between them belong to one crown: spruces have a ring of branches at every second or third block. */
    private static final int RINGS = 2;

    /** Where the blocks come from: a chunk, or what a test has put there. */
    interface Source {
        BlockState at(int x, int y, int z);

        /** Null: not known yet. */
        LandWorld.Paint paint(BlockState s);

        int light(int x, int y, int z);

        /** The height of the sea. */
        default int sea() {
            return 63;
        }

        /** The light of the sky, -1: nobody knows. */
        default int sky(int x, int y, int z) {
            return -1;
        }

        /** The height of the surface in a column outside of this chunk, {@link Integer#MIN_VALUE}: not known. */
        default int top(int x, int z) {
            return Integer.MIN_VALUE;
        }

        /** The lowest surface within a few chunks, {@link Integer#MAX_VALUE}: not known. What lies deeper than that is not seen from outside. */
        default int lowest() {
            return Integer.MAX_VALUE;
        }
    }

    /** What was read: 16 by 16 columns as one sees them from above, and behind them what is below those that hang in the air ({@link LandStack}). */
    long[] columns = new long[256];
    final String[] biomes = new String[256];
    private final IdentityHashMap<Holder<Biome>, String> names = new IdentityHashMap<>();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    /** False when a block's colour is not known yet: the render thread finds it out, then the chunk is read again. */
    boolean read(LevelChunk chunk, LandWorld world) {
        int x0 = world.chunkX(chunk) * 16, z0 = world.chunkZ(chunk) * 16, low = world.low();
        Source blocks = new Source() {
            @Override
            public BlockState at(int x, int y, int z) {
                return chunk.getBlockState(pos.set(x, y, z));
            }

            @Override
            public LandWorld.Paint paint(BlockState s) {
                return world.paint(s);
            }

            @Override
            public int light(int x, int y, int z) {
                return world.blockLight(pos.set(x, y, z));
            }

            @Override
            public int sea() {
                return chunk.getLevel().getSeaLevel();
            }

            @Override
            public int sky(int x, int y, int z) {
                return world.skyLight(pos.set(x, y, z));
            }

            @Override
            public int top(int x, int z) {
                LevelChunk c = world.chunk(x >> 4, z >> 4);
                return c == null ? Integer.MIN_VALUE : c.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15) + 1;
            }

            @Override
            public int lowest() {
                int least = Integer.MAX_VALUE;
                for (int k = 0; k < 81; k++) {
                    LevelChunk c = world.chunk((x0 >> 4) + k % 9 - 4, (z0 >> 4) + k / 9 - 4);
                    if (c == null) continue;
                    for (int p : PROBES) least = Math.min(least, c.getHeight(Heightmap.Types.WORLD_SURFACE, p & 15, p >> 4) + 1);
                }
                return least;
            }
        };
        for (int i = 0; i < 256; i++) tops[i] = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, i & 15, i >> 4);
        for (int i = 0; i < 256; i++) {
            Holder<Biome> biome = LandWorld.biome(chunk, x0 + (i & 15), Math.max(low, tops[i]), z0 + (i >> 4));
            biomes[i] = names.computeIfAbsent(biome, LandWorld::name);
            kinds[i] = biome.value();
        }
        return read(blocks, x0, z0, low);
    }

    /** The highest block of every column, and its biome. */
    final int[] tops = new int[256];
    final Biome[] kinds = new Biome[256];

    /** The columns of a chunk whose {@link #tops} and {@link #kinds} are there. */
    boolean read(Source blocks, int x0, int z0, int low) {
        boolean all = true;
        int lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE;
        long[] first = new long[256];
        for (int i = 0; i < 256; i++) {
            if ((first[i] = column(blocks, kinds[i], x0 + (i & 15), z0 + (i >> 4), tops[i], low)) == 0) all = false;
            lowest = Math.min(lowest, tops[i] + 1);
            highest = Math.max(highest, tops[i] + 1);
        }
        columns = first;
        if (!all) return false;
        int end = Math.max(low, Math.min(lowest, blocks.lowest()));
        again = false;
        if (highest - end > ROOM) rooms(blocks, x0, z0, low, end);
        // Nothing around tells that there may be air below it. It may be the middle of a large island.
        if (!again && columns.length == 256 && middle(blocks, x0, z0, low)) rooms(blocks, x0, z0, low, low);
        if (again) return false;
        for (int k = 0; k < columns.length; k += 256) trunks(columns, k);
        return true;
    }

    // ---- air below the surface

    /** Most rooms that are looked at in one column, from above. */
    private static final int ROOMS = 6;
    /** Of every column: how many rooms it has below its surface, from the floor ({@code rise}) to the ceiling of each, and what lies below it. */
    private final int[] rooms = new int[256], ceiling = new int[256 * ROOMS], rise = new int[256 * ROOMS], flood = new int[256 * ROOMS];
    private final long[] under = new long[256 * ROOMS];
    private final boolean[] met = new boolean[256 * ROOMS], open = new boolean[256 * ROOMS], alone = new boolean[256];
    /** A colour is not known yet: the chunk is read again. */
    private boolean again;

    /**
     * Looks for air below the surface: under an overhang, an arch, an island, a bridge. Every hill has caves as well, and nobody sees those from outside. So a room counts when light of the sky comes
     * into it or open air is beside it, and everything that hangs together with it does too. What lies below is a column of its own. Puts what was found into {@link #columns}.
     *
     * @param end the lowest height at which air below something can be seen from outside
     */
    private void rooms(Source blocks, int x0, int z0, int low, int end) {
        again = false;
        boolean any = false;
        for (int i = 0; i < 256; i++) {
            rooms[i] = 0;
            if (tops[i] - end < ROOM) continue;
            if (!look(blocks, i, x0 + (i & 15), z0 + (i >> 4), low, end)) {
                again = true;
                return;
            }
            any |= rooms[i] > 0;
        }
        if (!any) return;
        java.util.Arrays.fill(met, false);
        any = false;
        for (int i = 0; i < 256; i++) for (int k = 0; k < rooms[i]; k++) if (!met[i * ROOMS + k]) any |= flood(blocks, x0, z0, i * ROOMS + k);
        if (!any) return;
        for (int i = 0; i < 256; i++) alone[i] = rooms[i] > 0 && open[i * ROOMS] && lonely(i);
        long[] floors = new long[LandStack.MOST], out = columns;
        for (int i = 0; i < 256; i++) if (rooms[i] > 0) out = LandStack.put(out, 256, i, floors, stack(blocks, i, x0 + (i & 15), z0 + (i >> 4), floors));
        columns = out;
    }

    /** Finds the rooms of a column. False: something below it is not known yet. */
    private boolean look(Source blocks, int i, int x, int z, int low, int end) {
        int n = 0;
        for (int y = bed(columns[i]) - 1, air = 0; y >= low && n < ROOMS; y--) {
            BlockState state = blocks.at(x, y, z);
            boolean free = state.isAir();
            if (!free) {
                LandWorld.Paint paint = blocks.paint(state);
                if (paint == null) return false;
                free = paint.kind() == LandWorld.Paint.SMALL;
            }
            if (free) {
                if (air++ == 0 && y < end) break; // so deep nothing is seen from outside
                continue;
            }
            if (air == 0 && y < end) break;
            if (air >= ROOM) {
                long below = column(blocks, kinds[i], x, z, y, low);
                if (below == 0) return false;
                // Nothing at all below: an island of the End, which is drawn with a thin edge anyway.
                if (!LandColumn.solid(below)) break;
                int at = i * ROOMS + n++;
                ceiling[at] = y + air + 1;
                rise[at] = LandColumn.base(below);
                under[at] = below;
                y = bed(below);
            }
            air = 0;
        }
        rooms[i] = n;
        return true;
    }

    /** From where on down it is solid: below a tree, below the water. */
    private static int bed(long v) {
        return LandColumn.kind(v) == LandColumn.GROUND ? LandColumn.top(v) : LandColumn.ground(v);
    }

    /** From a room through all that hang together with it. Whether they are open to the outside. */
    private boolean flood(Source blocks, int x0, int z0, int from) {
        int count = 0, land = 0;
        boolean seen = false, edge = false;
        flood[count++] = from;
        met[from] = true;
        for (int f = 0; f < count; f++) {
            int room = flood[f], i = room / ROOMS, floor = rise[room], roof = ceiling[room], x = x0 + (i & 15), z = z0 + (i >> 4);
            if (!seen) seen = blocks.sky(x, roof - 1, z) > 0 || blocks.sky(x, floor + roof >> 1, z) > 0 || blocks.sky(x, floor, z) > 0;
            if (grown(blocks, under[room], floor, roof)) land++;
            for (int side = 0; side < 4; side++) {
                int n = beside(i, side);
                if (n < 0) {
                    edge = true;
                    int top = seen ? Integer.MIN_VALUE : blocks.top(x + (side == 0 ? 1 : side == 1 ? -1 : 0), z + (side == 2 ? 1 : side == 3 ? -1 : 0));
                    if (top != Integer.MIN_VALUE && top <= roof - 2) seen = true;
                    continue;
                }
                if (LandColumn.base(columns[n]) <= roof - 2 || LandColumn.kind(columns[n]) == LandColumn.VOID) seen = true;
                for (int k = 0; k < rooms[n]; k++) {
                    int other = n * ROOMS + k;
                    if (met[other] || Math.min(ceiling[other], roof) - Math.max(rise[other], floor) < 2) continue;
                    met[other] = true;
                    flood[count++] = other;
                }
            }
        }
        // It goes on in the next chunk, and no light comes in: a cave, or the air below the middle of a large island. Under that lies open land.
        if (!seen && edge) seen = land * 3 > count;
        for (int f = 0; f < count; f++) open[flood[f]] = seen;
        return seen;
    }

    /** So much air over the ground, and all of it above the sea, is no cave. */
    private static final int WIDE = 48;

    /** What lies under the open sky: grass, trees, sand, snow or the sea. The floor of a cave is bare. */
    private static boolean grown(Source blocks, long c, int floor, int roof) {
        return LandColumn.kind(c) == LandColumn.TREE || LandColumn.grassy(c) || LandColumn.kind(c) == LandColumn.WATER && LandColumn.top(c) == blocks.sea()
                || LandColumn.kind(c) == LandColumn.GROUND && (LandPaint.white(LandColumn.rgb(c)) || LandKind.of(c) == LandKind.SAND) || floor >= blocks.sea() && roof - floor >= WIDE;
    }

    /** The floors of a column with the open rooms between them, from above. Of more than two the two highest ones count. 1: it has none. */
    private int stack(Source blocks, int i, int x, int z, long[] floors) {
        int a = -1, b = -1, first = i * ROOMS;
        long v = columns[i];
        if (alone[i]) v = under[first++]; // as if it was not there
        for (int room = first; room < i * ROOMS + rooms[i]; room++) {
            if (!open[room]) continue;
            int high = ceiling[room] - rise[room];
            if (a < 0) a = room;
            else if (b < 0) b = room;
            else if (high > Math.min(ceiling[a] - rise[a], ceiling[b] - rise[b])) {
                if (ceiling[a] - rise[a] < ceiling[b] - rise[b]) a = b;
                b = room;
            }
        }
        if (a < 0) {
            floors[0] = v;
            return 1;
        }
        int n = slab(blocks, i, x, z, v, a, floors, 0, b < 0 ? 2 : 3);
        if (b >= 0) n = slab(blocks, i, x, z, under[a], b, floors, n, 2);
        int lowest = b < 0 ? a : b, sky = blocks.sky(x, rise[lowest], z);
        floors[n++] = LandColumn.dim(under[lowest], sky < 0 ? 1 : LandColumn.dimmed(sky));
        return n;
    }

    /** What stands over a room: the thing in the air, and what grows on it if there are enough floors. */
    private int slab(Source blocks, int i, int x, int z, long v, int room, long[] floors, int n, int needed) {
        int top = bed(v), thick = top - ceiling[room];
        long s = v;
        if (LandColumn.kind(v) != LandColumn.GROUND) {
            s = soil(blocks, kinds[i], x, top - 1, z, LandColumn.light(v));
            if (n + needed < LandStack.MOST) floors[n++] = v;
            else if (LandColumn.kind(v) == LandColumn.TREE) {
                s = LandColumn.leafy(LandColumn.floating(s, rise[room], thick), v);
                thick = LandColumn.thick(s);
                s = LandColumn.grounded(s);
            }
        }
        return LandStack.hang(floors, n, s, LandColumn.top(s) - thick, rise[room], needed - 1);
    }

    /** The ground below a tree or water. */
    private static long soil(Source blocks, Biome biome, int x, int y, int z, int light) {
        LandWorld.Paint p = blocks.paint(blocks.at(x, y, z));
        return LandColumn.of(LandColumn.GROUND, y + 1, y + 1, p == null ? 0x808080 : p.colour(biome, x, z), light, p != null && p.grassy());
    }

    /**
     * Whether this may be the middle of a large island. There is air below all four {@link #PROBES}, which a large cave has as well, but under an island lies open land, and the floor of a cave is bare.
     */
    private boolean middle(Source blocks, int x0, int z0, int low) {
        int bare = 0;
        for (int p : PROBES) {
            if (!look(blocks, p, x0 + (p & 15), z0 + (p >> 4), low, low)) return false;
            if (rooms[p] == 0 || ceiling[p * ROOMS] - rise[p * ROOMS] < HIGH) return false;
            if (!grown(blocks, under[p * ROOMS], rise[p * ROOMS], ceiling[p * ROOMS]) && ++bare > 1) return false;
        }
        return true;
    }

    /** The column to one side in the same chunk, or -1. */
    private static int beside(int at, int side) {
        int x = (at & 15) + (side == 0 ? 1 : side == 1 ? -1 : 0), z = (at >> 4) + (side == 2 ? 1 : side == 3 ? -1 : 0);
        return x < 0 || z < 0 || x > 15 || z > 15 ? -1 : z << 4 | x;
    }

    /** A thin thing in the air that hardly goes on to any side: the end of a branch, a lamp. A bridge has two neighbours, and what is beyond the edge of the chunk counts as one. */
    private boolean lonely(int at) {
        int top = bed(columns[at]), low = ceiling[at * ROOMS];
        if (top - low > THIN) return false;
        int beside = 0;
        for (int side = 0; side < 4; side++) {
            int n = beside(at, side);
            if (n < 0 || LandColumn.base(columns[n]) > low && (rooms[n] == 0 || ceiling[n * ROOMS] < top)) beside++;
        }
        return beside < 2;
    }

    /** In the column of a trunk no leaf says how far down the crown goes. The ones beside it do: without this a crown would have a hole with four walls around every trunk. */
    static void trunks(long[] columns, int first) {
        for (int at = 0; at < 256; at++) {
            long c = columns[first + at];
            if (!LandColumn.trunk(c)) continue;
            int x = at & 15, z = at >> 4, lowest = LandColumn.ground(c) + LandColumn.gap(c);
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), nz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (nx < 0 || nz < 0 || nx > 15 || nz > 15) continue;
                long n = columns[first + (nz << 4 | nx)];
                if (LandColumn.shaped(n) && LandColumn.top(n) >= lowest) lowest = Math.min(lowest, LandColumn.ground(n) + LandColumn.gap(n));
            }
            columns[first + at] = LandColumn.shaped(c, Math.max(0, lowest - LandColumn.ground(c)), LandColumn.tree(c), true);
        }
    }

    long column(Source blocks, Biome biome, int x, int z, int y, int low) {
        int water = Integer.MIN_VALUE, crown = Integer.MIN_VALUE, crownColour = 0, light = -1, tree = 0;
        // The lowest leaf of the crown, and the lowest block of it that was met without much air between: a leaf, a branch or the trunk.
        int leafEnd = y, last = y;
        boolean snowy = false, capped = false, wood = false;
        for (; y >= low; y--) {
            BlockState state = blocks.at(x, y, z);
            if (state.isAir()) continue;
            LandWorld.Paint paint = blocks.paint(state);
            if (paint == null) return 0;
            if (light < 0 && paint.kind() != LandWorld.Paint.SMALL) light = blocks.light(x, y + 1, z);
            // Snow on a tree is not the ground: a wood in the snow would be a field of white towers.
            if (state.is(Blocks.SNOW) && y > low) {
                LandWorld.Paint under = blocks.paint(blocks.at(x, y - 1, z));
                if (under == null) return 0;
                if (under.kind() == LandWorld.Paint.LEAVES) {
                    snowy = crown == Integer.MIN_VALUE;
                    continue;
                }
            }
            switch (paint.kind()) {
                case LandWorld.Paint.SMALL -> {
                }
                case LandWorld.Paint.WATER -> {
                    if (water == Integer.MIN_VALUE) water = y + 1;
                    if (water - y >= DEEPEST) return wet(biome, crown, leafEnd, crownColour, capped, tree, wood, water, y, 0x8C8260, light, x, z);
                }
                case LandWorld.Paint.LEAVES -> {
                    if (crown == Integer.MIN_VALUE && water == Integer.MIN_VALUE) {
                        crown = y + 1;
                        crownColour = paint.colour(biome, x, z);
                        capped = snowy;
                        tree = paint.tree();
                        leafEnd = last = y;
                    } else if (last - y <= RINGS + 1) {
                        leafEnd = last = y;
                        wood = false;
                    }
                    // What grows below, a bush or the branches of a lower tree, belongs to another crown, and only one has room in a column.
                }
                default -> {
                    if (paint.kind() == LandWorld.Paint.TRUNK && hangs(blocks, x, z, y, low)) {
                        // Leaves above it hang there as well.
                        crown = Integer.MIN_VALUE;
                        light = -1;
                        continue;
                    }
                    // A trunk below its leaves is not the ground.
                    if (crown != Integer.MIN_VALUE && paint.kind() == LandWorld.Paint.TRUNK) {
                        if (last - y <= RINGS + 1) {
                            last = y;
                            wood = true;
                        }
                        continue;
                    }
                    int rgb = paint.colour(biome, x, z);
                    wood &= last <= y + 2; // else a branch
                    if (water != Integer.MIN_VALUE) return wet(biome, crown, leafEnd, crownColour, capped, tree, wood, water, y + 1, rgb, light, x, z);
                    if (crown != Integer.MIN_VALUE) return crown(crown, leafEnd, y + 1, crownColour, capped, tree, wood, light);
                    long c = LandColumn.of(LandColumn.GROUND, y + 1, y + 1, rgb, light, paint.grassy() && !state.is(Blocks.SNOW));
                    if (state.is(Blocks.SNOW) || snow(state)) c = white(blocks, c, x, state.is(Blocks.SNOW) ? y - 1 : y, z, low);
                    return c;
                }
            }
        }
        if (crown != Integer.MIN_VALUE) return crown(crown, leafEnd, crown - 4, crownColour, capped, tree, wood, light);
        return LandColumn.nothing();
    }

    private static boolean snow(BlockState s) {
        return s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW);
    }

    private static boolean ice(BlockState s) {
        return s.is(Blocks.PACKED_ICE) || s.is(Blocks.BLUE_ICE);
    }

    /**
     * What the snow lies on, and whether it is more than a layer. In plains and woods it is one, in groves and between ice spikes a whole
     * block of it lies on the earth, on high mountains several on stone. Under those there may be a little ice, only spikes are all of it.
     */
    private static long white(Source blocks, long c, int x, int y, int z, int low) {
        int from = y, end = Math.max(low, y - SNOW);
        BlockState under = blocks.at(x, y, z);
        while (y > end && snow(under)) under = blocks.at(x, --y, z);
        if (y < from) c = LandColumn.markDrift(c);
        if (ice(under) && y - ICE > low && ice(blocks.at(x, y - ICE, z))) c = LandColumn.markIcy(c);
        return earth(under) ? LandColumn.markGrassy(c) : c;
    }

    /** Snow lies on stone and ice too, no earth shows there. By name: what the game's tag for earth holds is another list in every version. */
    private static boolean earth(BlockState s) {
        return s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT) || s.is(Blocks.PODZOL) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.MYCELIUM);
    }

    /** A thin thing in the air: at most {@link #THIN} blocks, and nothing for {@link #HIGH} blocks below. */
    private static boolean hangs(Source blocks, int x, int z, int y, int low) {
        int from = y - 1, thin = y - THIN;
        while (from >= thin && from > low && !blocks.at(x, from, z).isAir()) from--;
        if (from < thin || from - HIGH < low) return false;
        for (int k = from; k > from - HIGH; k--) if (!blocks.at(x, k, z).isAir()) return false;
        return true;
    }

    /** {@code end}: the lowest leaf, {@code wood}: a trunk goes from there to the ground. */
    private static long crown(int top, int end, int ground, int leaves, boolean capped, int tree, boolean wood, int light) {
        // A tree on an island reaches over the edge of it. So much air a tree cannot tell about: its leaves would go on down to where it can. They float by themselves.
        if (end - ground > LandColumn.MOST_GAP)
            return LandColumn.floating(LandColumn.of(LandColumn.GROUND, top, top, capped ? LandPaint.SNOW : leaves, light, false), ground, top - end);
        long c = LandColumn.tree(top, ground, end - ground, leaves, light, tree, wood);
        return capped ? LandColumn.markCapped(c) : c;
    }

    private static long wet(Biome biome, int crown, int end, int crownColour, boolean capped, int tree, boolean wood, int water, int floor, int rgb, int light, int x, int z) {
        if (crown != Integer.MIN_VALUE) return crown(crown, end, water, crownColour, capped, tree, wood, light);
        return LandColumn.water(water, floor, biome.getWaterColor(), light, LandPaint.bed(rgb));
    }
}
