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
    /** Leaves with so much air between them belong to one crown: spruces have a ring of branches at every second or third block. */
    private static final int RINGS = 2;

    /** Where the blocks come from: a chunk, or what a test has put there. */
    interface Source {
        BlockState at(int x, int y, int z);

        /** Null: not known yet. */
        LandWorld.Paint paint(BlockState s);

        int light(int x, int y, int z);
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
        };
        boolean all = true;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                Holder<Biome> biome = LandWorld.biome(chunk, x0 + x, Math.max(low, y), z0 + z);
                biomes[z * 16 + x] = names.computeIfAbsent(biome, LandWorld::name);
                long c = column(blocks, biome.value(), x0 + x, z0 + z, y, low);
                if (c == 0) all = false;
                columns[z * 16 + x] = c;
            }
        }
        trunks(columns);
        return all;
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
                    if (hangs(blocks, x, z, y, low)) {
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
                    if (crown != Integer.MIN_VALUE && leafEnd - y - 1 <= LandColumn.MOST_GAP) return crown(crown, leafEnd, y + 1, crownColour, capped, tree, wood, light);
                    long c = LandColumn.of(LandColumn.GROUND, y + 1, y + 1, rgb, light, paint.grassy() && !state.is(Blocks.SNOW));
                    return state.is(Blocks.SNOW) || snow(state) ? white(blocks, c, x, state.is(Blocks.SNOW) ? y - 1 : y, z, low) : c;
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
