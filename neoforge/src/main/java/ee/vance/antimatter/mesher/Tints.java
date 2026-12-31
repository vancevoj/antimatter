package ee.vance.antimatter.mesher;

import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintCache;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.SingleValuePalette;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

import java.util.Arrays;

/**
 * The colors of grass, leaves and water in one section. The game mixes the biomes of 25 columns for every block; where
 * all biomes around are the same the mix is known at once, elsewhere each column's color is looked up once.
 */
final class Tints {
    static final int GRASS = 0, LEAVES = 1, DRY = 2, WATER = 3, KINDS = 4;
    private static final ColorResolver[] RESOLVERS = {BiomeColors.GRASS_COLOR_RESOLVER, BiomeColors.FOLIAGE_COLOR_RESOLVER, BiomeColors.DRY_FOLIAGE_COLOR_RESOLVER, BiomeColors.WATER_COLOR_RESOLVER};
    /** One layer below the section too: the upper half of tall grass takes the color of the block below. */
    private static final int LAYERS = 17;

    // ---------------------------------------------------------------- where a block's color comes from

    /** FIXED: always {@code color}. BLEND: the biome mix {@code color} at the block or {@code dy} below it. ASK: only the source itself knows. */
    record Source(int how, int color, int dy, BlockTintSource game) {
    }

    static final int FIXED = 0, BLEND = 1, ASK = 2;

    /** Asks a source what it looks at. Only the game's own are trusted to do the same at every place. */
    static Source source(BlockTintSource s, BlockState state) {
        Source ask = new Source(ASK, 0, 0, s);
        if (s == null || !Table.own(s.getClass()) && s.getClass() != net.neoforged.neoforge.client.fluid.FluidTintSources.water().getClass()) return ask;
        try {
            Watch a = new Watch(0xFF123456), b = new Watch(0xFFABCDEF);
            BlockPos p = new BlockPos(1000, 70, -3000), q = new BlockPos(-77, 5, 12345);
            int x = s.colorInWorld(state, a, p), y = s.colorInWorld(state, b, q);
            if (a.asked == 0 && b.asked == 0 && x == y) return new Source(FIXED, x, 0, s);
            if (a.asked != 1 || b.asked != 1 || x != a.answer || y != b.answer || a.resolver != b.resolver) return ask;
            int dy = a.at.getY() - p.getY();
            if (dy < -1 || dy > 0 || !a.at.equals(p.offset(0, dy, 0)) || !b.at.equals(q.offset(0, dy, 0))) return ask;
            for (int k = 0; k < KINDS; k++) if (RESOLVERS[k] == a.resolver) return new Source(BLEND, k, dy, s);
        } catch (RuntimeException e) {
            // it wants more than a color: ask it each time
        }
        return ask;
    }

    /** A world that notes which color it is asked for and knows nothing else. */
    private static final class Watch implements BlockAndTintGetter {
        final int answer;
        int asked;
        ColorResolver resolver;
        BlockPos at;

        Watch(int answer) {
            this.answer = answer;
        }

        @Override
        public int getBlockTint(BlockPos pos, ColorResolver color) {
            asked++;
            at = pos.immutable();
            resolver = color;
            return answer;
        }

        private static UnsupportedOperationException no() {
            return new UnsupportedOperationException();
        }

        @Override
        public CardinalLighting cardinalLighting() {
            throw no();
        }

        @Override
        public LevelLightEngine getLightEngine() {
            throw no();
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            throw no();
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            throw no();
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            throw no();
        }

        @Override
        public int getHeight() {
            throw no();
        }

        @Override
        public int getMinY() {
            throw no();
        }
    }

    // ---------------------------------------------------------------- one section

    private ClientLevel level;
    private int bx, by, bz, radius, wide;
    /** The nine chunks around, and their biomes in the three sections a layer may be in (0: the one below). */
    private final ChunkAccess[] chunks = new ChunkAccess[9];
    private final PalettedContainerRO<?>[][] biomes = new PalettedContainerRO<?>[2][];
    /** The one biome of all columns near, when there is only one. */
    private final Biome[] only = new Biome[2];
    private final boolean[] looked = new boolean[2];
    private boolean chunksKnown;
    private Biome plains;

    /** Per kind and layer: 0 unknown, 1 one color, 2 each column its own. */
    private final byte[] state = new byte[KINDS * LAYERS];
    private final int[] one = new int[KINDS * LAYERS];
    private final int[][] columns = new int[KINDS][];
    private int used;
    /**
     * The game's own memory of finished mixes, one layer of this chunk each (-1: not mixed yet). It belongs to the
     * result: a mix stays as it was when a neighbor chunk is unloaded, while a new one would take plains for it.
     */
    private final int[][] kept = new int[KINDS * LAYERS][];
    private final BlockTintCache.CacheData[] chunk = new BlockTintCache.CacheData[KINDS];

    void begin(ClientLevel level, int bx, int by, int bz) {
        this.level = level;
        this.bx = bx;
        this.by = by;
        this.bz = bz;
        int r = Minecraft.getInstance().options.biomeBlendRadius().get();
        if (r != radius) {
            radius = r;
            Arrays.fill(columns, null);
        }
        wide = 16 + 2 * r;
    }

    void end() {
        if (used != 0) {
            for (int k = 0; k < KINDS * LAYERS; k++) {
                if (state[k] == 2) {
                    int[] c = columns[k / LAYERS];
                    int size = wide * wide;
                    if (c != null) Arrays.fill(c, k % LAYERS * size, (k % LAYERS + 1) * size, 0);
                }
                state[k] = 0;
            }
            Arrays.fill(kept, null);
            Arrays.fill(chunk, null);
            used = 0;
        }
        if (chunksKnown) {
            Arrays.fill(chunks, null);
            Arrays.fill(biomes, null);
            Arrays.fill(only, null);
            Arrays.fill(looked, false);
            chunksKnown = false;
        }
        level = null;
        plains = null;
    }

    /** The color of a kind at a block of the section (y from -1). */
    int blend(int kind, int x, int y, int z) {
        int k = kind * LAYERS + y + 1, at = z << 4 | x;
        int[] layer = kept[k];
        if (layer == null) layer = keep(kind, y, k);
        int known = layer[at];
        return known != -1 ? known : (layer[at] = mix(kind, x, y, z, k));
    }

    private int[] keep(int kind, int y, int k) {
        used++;
        BlockTintCache.CacheData c = chunk[kind];
        if (c == null) c = chunk[kind] = level.tintCaches.get(RESOLVERS[kind]).findOrCreateChunkCache(bx >> 4, bz >> 4);
        return kept[k] = c.getLayer(by + y);
    }

    private int mix(int kind, int x, int y, int z, int k) {
        byte s = state[k];
        if (s == 0) s = open(kind, y, k);
        if (s == 1) return one[k];
        if (radius == 0) return column(kind, x, y, z);
        int r = radius, w = wide, size = w * w, side = 2 * r + 1, n = side * side;
        int[] c = columns[kind];
        long sum = 0;
        for (int dz = 0; dz < side; dz++) {
            int row = (y + 1) * size + (z + dz) * w + x;
            for (int dx = 0; dx < side; dx++) {
                int v = c[row + dx];
                if (v == 0) c[row + dx] = v = column(kind, x + dx - r, y, z + dz - r) | 0xFF000000;
                sum += (long) (v >> 16 & 255) << 42 | (long) (v >> 8 & 255) << 21 | v & 255;
            }
        }
        return 0xFF000000 | (int) (sum >>> 42) / n << 16 | (int) (sum >>> 21 & 0x1FFFFF) / n << 8 | (int) (sum & 0x1FFFFF) / n;
    }

    private byte open(int kind, int y, int k) {
        int s = y < 0 ? 0 : 1;
        if (!looked[s]) look(s);
        Biome b = only[s];
        if (b != null && (kind != GRASS || flat(b))) {
            int c = RESOLVERS[kind].getColor(b, bx, bz);
            one[k] = radius == 0 ? c : c | 0xFF000000;
            return state[k] = 1;
        }
        if (radius != 0 && columns[kind] == null) columns[kind] = new int[wide * wide * LAYERS];
        return state[k] = 2;
    }

    /** Grass has one color all over the biome (swamps have two, by a noise). */
    private static boolean flat(Biome b) {
        var m = b.getSpecialEffects().grassColorModifier();
        return m == BiomeSpecialEffects.GrassColorModifier.NONE || m == BiomeSpecialEffects.GrassColorModifier.DARK_FOREST;
    }

    /** Finds the biome data of the nine chunks at one of the two heights, and whether all of it is one biome. */
    private void look(int s) {
        int cx = bx >> 4, cz = bz >> 4;
        if (!chunksKnown) {
            for (int i = 0; i < 9; i++) chunks[i] = level.getChunk(cx - 1 + i % 3, cz - 1 + i / 3, ChunkStatus.BIOMES, false);
            chunksKnown = true;
        }
        // above and below the world the game takes the nearest layer of it
        int y = Math.clamp(s == 0 ? by - 1 : by, level.getMinY(), level.getMaxY());
        PalettedContainerRO<?>[] found = new PalettedContainerRO<?>[9];
        Biome all = null;
        boolean same = true;
        for (int i = 0; i < 9; i++) {
            if (radius == 0 && i != 4) continue;
            ChunkAccess c = chunks[i];
            Biome b;
            if (c == null) {
                b = plains();
            } else {
                found[i] = c.getSection(c.getSectionIndex(y)).getBiomes();
                b = found[i] instanceof PalettedContainer<?> p && p.data.palette() instanceof SingleValuePalette<?> v ? ((Holder<?>) v.valueFor(0)).value() instanceof Biome x ? x : null : null;
            }
            if (b == null || all != null && all != b) same = false;
            all = b;
        }
        biomes[s] = found;
        only[s] = same ? all : null;
        looked[s] = true;
    }

    private Biome plains() {
        if (plains == null) plains = level.getUncachedBiome(0, 0, 0).value();
        return plains;
    }

    private int column(int kind, int x, int y, int z) {
        int s = y < 0 ? 0 : 1;
        PalettedContainerRO<?> p = biomes[s][(x >> 4) + 1 + ((z >> 4) + 1) * 3];
        Biome b = p == null ? plains() : (Biome) ((Holder<?>) p.get(x & 15, Math.clamp(by + y, level.getMinY(), level.getMaxY()) & 15, z & 15)).value();
        return RESOLVERS[kind].getColor(b, bx + x, bz + z);
    }
}
