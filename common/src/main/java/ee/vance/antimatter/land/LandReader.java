package ee.vance.antimatter.land;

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
    /** What is at most so thick and has so much air below it is no ground: a branch over a cliff, a bridge, an arch. The land would fill it up to a thin tower. */
    private static final int THIN = 4, HIGH = 9;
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
    }

    final long[] columns = new long[256];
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
        for (int i = 0; i < 256; i++) if ((columns[i] = column(blocks, kinds[i], x0 + (i & 15), z0 + (i >> 4), tops[i], low)) == 0) all = false;
        if (all) all = islands(blocks, x0, z0, low);
        trunks(columns);
        return all;
    }

    // ---- what floats

    private final long[] high = new long[256];
    private final int[] flood = new int[256];
    private final boolean[] met = new boolean[256];
    /** Down to here air is looked for below a column; {@link Integer#MAX_VALUE}: nobody asks for what floats. */
    private int deep = Integer.MAX_VALUE;

    /**
     * Finds what floats and puts it into {@link #columns}, which hold the ground so far, with a pillar below everything that is thick. Air below a column does not say that it floats: a hill
     * with a cave has that too, and it has to stay a hill, with its trees. So what hangs together is looked at as one, and it floats if its edge is open for more than twice as
     * long as it leans on the ground: an island, a ship, a bridge between two cliffs, but no cave and no overhang. False: a colour is not known yet.
     */
    private boolean islands(Source blocks, int x0, int z0, int low) {
        int lowest = Integer.MAX_VALUE;
        boolean steep = false;
        for (int i = 0; i < 256; i++) {
            int y = tops[i];
            lowest = Math.min(lowest, y);
            steep |= (i & 15) > 0 && Math.abs(y - tops[i - 1]) >= HIGH || i > 15 && Math.abs(y - tops[i - 16]) >= HIGH;
        }
        // What floats is seen from the side, so there is a high step, and its lower side is above the lowest surface. Only the middle of a large island has neither.
        boolean middle = middle(blocks, x0, z0, low);
        if (!steep && !middle) return true;
        int end = middle ? low : Math.max(low, lowest);
        boolean all = true, any = false;
        for (int i = 0; i < 256; i++) {
            high[i] = 0;
            if (tops[i] <= end) continue;
            deep = end;
            long c = column(blocks, kinds[i], x0 + (i & 15), z0 + (i >> 4), tops[i], low);
            deep = Integer.MAX_VALUE;
            rest[i] = 0;
            if (c == 0) all = false;
            else if (LandColumn.floating(c)) {
                high[i] = c;
                rest[i] = below;
                any = true;
            }
        }
        if (!any || !all) return all;
        settle(high, null);
        // What lies below something that floats may float as well: the floor of a hall, a lower island. It is tried in the same way, and what is up there for certain counts as air.
        any = false;
        for (int i = 0; i < 256; i++) {
            if (high[i] == 0 || !LandColumn.floating(rest[i])) rest[i] = 0;
            any |= rest[i] != 0;
        }
        if (any) settle(rest, high);
        for (int i = 0; i < 256; i++) {
            if (rest[i] == 0) continue;
            int top = LandColumn.top(high[i]), under = top - LandColumn.thick(high[i]), lower = LandColumn.top(rest[i]) - LandColumn.thick(rest[i]);
            // A hall is filled, far below another island there is only room for one of the two.
            boolean one = under - LandColumn.top(rest[i]) <= HALL && top - lower <= LandColumn.MOST_THICK;
            high[i] = LandColumn.floating(high[i], LandColumn.ground(rest[i]), one ? top - lower : top - under);
        }
        for (int i = 0; i < 256; i++) if (high[i] != 0 && !lonely(high, i)) columns[i] = high[i];
        return true;
    }

    /** What is below the uppermost thing that floats, if that floats too. */
    private final long[] rest = new long[256];
    private long below;
    /** Rooms up to this height belong to what is around them. */
    private static final int HALL = 24;

    /** Takes out of {@code high} what leans on the ground. {@code above}: what floats for certain above it, or null. */
    private void settle(long[] high, long[] above) {
        java.util.Arrays.fill(met, false);
        for (int i = 0; i < 256; i++) {
            if (high[i] == 0 || met[i]) continue;
            int count = 0, open = 0, leans = 0;
            flood[count++] = i;
            met[i] = true;
            for (int k = 0; k < count; k++) {
                int at = flood[k], under = LandColumn.top(high[at]) - LandColumn.thick(high[at]);
                for (int side = 0; side < 4; side++) {
                    int n = beside(at, side);
                    if (n < 0) continue;
                    if (above != null && above[n] != 0 && LandColumn.apart(high[at], above[n]) < HIGH) open++;
                    else if (high[n] == 0 && above != null && above[n] != 0) {
                        if (LandColumn.ground(above[n]) > under - HIGH) leans++;
                        else open++;
                    } else if (high[n] == 0) {
                        int ground = LandColumn.kind(columns[n]) == LandColumn.TREE ? LandColumn.ground(columns[n]) : LandColumn.top(columns[n]);
                        if (LandColumn.solid(columns[n]) && ground > under - HIGH) leans++; // no air is seen there that would be worth it
                        else open++;
                    } else if (LandColumn.apart(high[at], high[n]) >= HIGH) open++;
                    else if (!met[n]) {
                        met[n] = true;
                        flood[count++] = n;
                    }
                }
            }
            if (open <= 2 * leans && (above != null || open + leans > 0)) for (int k = 0; k < count; k++) high[flood[k]] = 0;
        }
    }

    /** So much air under a whole chunk, and all of it above the sea, is no cave. */
    private static final int WIDE = 48;

    /**
     * Whether this may be the middle of a large island. There is air below all four {@link #PROBES}, which a large cave has as well, but under an island lies open land: grass, trees, sand,
     * snow or the sea, and the floor of a cave is bare.
     */
    private boolean middle(Source blocks, int x0, int z0, int low) {
        int bare = 0;
        for (int p : PROBES) {
            int x = x0 + (p & 15), z = z0 + (p >> 4), under = under(blocks, x, z, tops[p], low, low);
            if (under == NONE) return false;
            long c = column(blocks, kinds[p], x, z, under - 1, low);
            boolean open = LandColumn.kind(c) == LandColumn.TREE || LandColumn.grassy(c) || LandColumn.kind(c) == LandColumn.WATER && LandColumn.top(c) == blocks.sea()
                    || LandColumn.kind(c) == LandColumn.GROUND && (LandPaint.white(LandColumn.rgb(c)) || LandKind.of(c) == LandKind.SAND);
            if (!open && (!LandColumn.solid(c) || under <= blocks.sea() || under - LandColumn.top(c) < WIDE) && ++bare > 1) return false;
        }
        return true;
    }

    /** The column to one side in the same chunk, or -1. */
    private static int beside(int at, int side) {
        int x = (at & 15) + (side == 0 ? 1 : side == 1 ? -1 : 0), z = (at >> 4) + (side == 2 ? 1 : side == 3 ? -1 : 0);
        return x < 0 || z < 0 || x > 15 || z > 15 ? -1 : z << 4 | x;
    }

    /** A thin thing in the air that hardly goes on to any side: the end of a branch, a lamp. A bridge has two neighbours, and what is beyond the edge of the chunk counts as one. */
    private static boolean lonely(long[] high, int at) {
        if (LandColumn.thick(high[at]) > THIN) return false;
        int beside = 0;
        for (int side = 0; side < 4; side++) {
            int n = beside(at, side);
            if (n < 0 || high[n] != 0 && LandColumn.apart(high[at], high[n]) < 0) beside++;
        }
        return beside < 2;
    }

    private static final int NONE = Integer.MIN_VALUE;

    /** The lowest block of what stands at {@code y}, if there is enough air below it: {@link #HIGH} blocks. Small holes belong to it. {@link #NONE}: it goes down to {@code deep}, or too far. */
    private static int under(Source blocks, int x, int z, int y, int deep, int low) {
        int last = y, end = Math.max(deep, y - LandColumn.MOST_THICK);
        for (int k = y - 1; k >= low; k--) {
            if (!blocks.at(x, k, z).isAir()) {
                if (k < end) return NONE;
                last = k;
            } else if (last - k >= HIGH) return last;
            else if (last <= end) return NONE;
        }
        return NONE;
    }

    private static final long NOT_YET = -1;

    /** {@code c}, a column of ground, as something that floats. 0: it stands on the ground. {@link #NOT_YET}: a colour below it is not known. {@code y}: its uppermost solid block. */
    private long afloat(Source blocks, Biome biome, long c, int x, int z, int y, int low) {
        int under = under(blocks, x, z, y, deep, low);
        if (under == NONE) return 0;
        long below = column(blocks, biome, x, z, under - 1, low);
        if (below == 0) return NOT_YET;
        // Nothing at all below: an island of the End, which is drawn with a thin edge anyway.
        if (!LandColumn.solid(below)) return 0;
        this.below = below;
        return LandColumn.floating(c, LandColumn.kind(below) == LandColumn.TREE ? LandColumn.ground(below) : LandColumn.top(below), LandColumn.top(c) - under);
    }

    /** In the column of a trunk no leaf says how far down the crown goes. The ones beside it do: without this a crown would have a hole with four walls around every trunk. */
    static void trunks(long[] columns) {
        for (int at = 0; at < 256; at++) {
            long c = columns[at];
            if (!LandColumn.trunk(c)) continue;
            int x = at & 15, z = at >> 4, lowest = LandColumn.ground(c) + LandColumn.gap(c);
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), nz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
                if (nx < 0 || nz < 0 || nx > 15 || nz > 15) continue;
                long n = columns[nz << 4 | nx];
                if (LandColumn.shaped(n) && LandColumn.top(n) >= lowest) lowest = Math.min(lowest, LandColumn.ground(n) + LandColumn.gap(n));
            }
            columns[at] = LandColumn.shaped(c, Math.max(0, lowest - LandColumn.ground(c)), LandColumn.tree(c), true);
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
                    if ((paint.kind() == LandWorld.Paint.TRUNK || deep == Integer.MAX_VALUE) && hangs(blocks, x, z, y, low)) {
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
                    // A tree or water on an island: there is only room for one thing in a column, so what it stands on goes up to its top.
                    boolean over = crown != Integer.MIN_VALUE && leafEnd - y - 1 <= LandColumn.MOST_GAP || water != Integer.MIN_VALUE;
                    if (over && deep != Integer.MAX_VALUE) {
                        long high = crown != Integer.MIN_VALUE ? LandColumn.of(LandColumn.GROUND, crown, crown, crownColour, light, false) : LandColumn.of(LandColumn.GROUND, water, water, LandPaint.scale(biome.getWaterColor(), .6), light, false);
                        if ((high = afloat(blocks, biome, high, x, z, y, low)) != 0) return high == NOT_YET ? 0 : high;
                    }
                    if (water != Integer.MIN_VALUE) return wet(biome, crown, leafEnd, crownColour, capped, tree, wood, water, y + 1, rgb, light, x, z);
                    if (crown != Integer.MIN_VALUE && leafEnd - y - 1 <= LandColumn.MOST_GAP) return crown(crown, leafEnd, y + 1, crownColour, capped, tree, wood, light);
                    long c = LandColumn.of(LandColumn.GROUND, y + 1, y + 1, rgb, light, paint.grassy() && !state.is(Blocks.SNOW));
                    if (state.is(Blocks.SNOW) || snow(state)) c = white(blocks, c, x, state.is(Blocks.SNOW) ? y - 1 : y, z, low);
                    long high = deep == Integer.MAX_VALUE ? 0 : afloat(blocks, biome, c, x, z, y, low);
                    return high == NOT_YET ? 0 : high != 0 ? high : c;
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
        long c = LandColumn.tree(top, ground, end - ground, leaves, light, tree, wood);
        return capped ? LandColumn.markCapped(c) : c;
    }

    private static long wet(Biome biome, int crown, int end, int crownColour, boolean capped, int tree, boolean wood, int water, int floor, int rgb, int light, int x, int z) {
        if (crown != Integer.MIN_VALUE) return crown(crown, end, water, crownColour, capped, tree, wood, light);
        return LandColumn.water(water, floor, biome.getWaterColor(), light, LandPaint.bed(rgb));
    }
}
